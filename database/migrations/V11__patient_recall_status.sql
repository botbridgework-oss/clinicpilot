-- =============================================================================
-- ClinicPilot V11: patient recall status (stage 3: automatic overdue detection)
--
-- Each recall now carries where the patient stands on it. A background job in
-- the API keeps it up to date; nothing here sends a message.
--
--   * patient_recalls.status             UPCOMING, DUE_TODAY, OVERDUE, BOOKED
--     or COMPLETED, and status_changed_at, when it last changed.
--   * patient_recall_status(...)         the one place the rule is written.
--   * recall_clinics_with_stale_status   tells the job which clinics have a
--     recall whose stored status is out of date, in the style of the V7
--     function: owner's rights, returns clinic ids only.
--
-- Adds two columns, an index and two functions. Existing recalls start as
-- UPCOMING and are corrected by the job's first run. Changes no other table.
-- =============================================================================

ALTER TABLE patient_recalls
    ADD COLUMN status            text        NOT NULL DEFAULT 'UPCOMING',
    ADD COLUMN status_changed_at timestamptz NOT NULL DEFAULT now(),
    ADD CONSTRAINT patient_recalls_status_valid
        CHECK (status IN ('UPCOMING', 'DUE_TODAY', 'OVERDUE', 'BOOKED', 'COMPLETED'));

-- Overdue recalls of a clinic, and counts by status.
CREATE INDEX patient_recalls_clinic_status_idx ON patient_recalls (clinic_id, status);

-- Where a patient stands on one recall, as of p_today (the clinic's date).
--
--   COMPLETED   the patient had a completed visit after the visit that asked
--               for the follow-up
--   BOOKED      otherwise, they have an appointment after that visit that is
--               booked or under way
--   OVERDUE     otherwise, the follow-up date has passed
--   DUE_TODAY   otherwise, the follow-up date is today
--   UPCOMING    otherwise
--
-- Runs with the caller's rights, so row-level security applies as usual.
CREATE FUNCTION patient_recall_status(p_recall patient_recalls, p_today date)
    RETURNS text
    LANGUAGE sql STABLE
    SET search_path = public, pg_temp AS
$$
    SELECT CASE
        WHEN EXISTS (SELECT 1
                     FROM appointments asked
                     JOIN appointments later
                       ON later.clinic_id = asked.clinic_id
                      AND later.patient_id = p_recall.patient_id
                      AND later.appointment_date > asked.appointment_date
                      AND later.status = 'COMPLETED'
                     WHERE asked.clinic_id = p_recall.clinic_id AND asked.id = p_recall.appointment_id)
            THEN 'COMPLETED'
        WHEN EXISTS (SELECT 1
                     FROM appointments asked
                     JOIN appointments later
                       ON later.clinic_id = asked.clinic_id
                      AND later.patient_id = p_recall.patient_id
                      AND later.appointment_date > asked.appointment_date
                      AND later.status IN ('BOOKED', 'CHECKED_IN', 'IN_CONSULTATION')
                     WHERE asked.clinic_id = p_recall.clinic_id AND asked.id = p_recall.appointment_id)
            THEN 'BOOKED'
        WHEN p_recall.follow_up_date < p_today THEN 'OVERDUE'
        WHEN p_recall.follow_up_date = p_today THEN 'DUE_TODAY'
        ELSE 'UPCOMING'
    END
$$;

GRANT EXECUTE ON FUNCTION patient_recall_status(patient_recalls, date) TO clinicpilot_app;

-- The job runs without a signed-in user, so it cannot see any clinic's rows.
-- This tells it which clinics have work, and nothing else.
CREATE FUNCTION recall_clinics_with_stale_status(p_today date)
    RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
    SELECT DISTINCT r.clinic_id
    FROM patient_recalls r
    WHERE r.status <> patient_recall_status(r, p_today)
$$;

REVOKE ALL ON FUNCTION recall_clinics_with_stale_status(date) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION recall_clinics_with_stale_status(date) TO clinicpilot_app;
