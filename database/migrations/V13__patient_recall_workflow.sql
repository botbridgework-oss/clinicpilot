-- =============================================================================
-- ClinicPilot V13: patient recall workflow (stage 5: receptionist workflow)
--
-- What the front desk does about a recall: record that the patient was
-- contacted, put the recall aside until a later date, or mark it completed.
--
--   * patient_recalls.snoozed_until             put aside until this date
--   * patient_recalls.closed_at / _by / _note   marked completed by hand
--   * patient_recall_contacts                   every contact with a patient
--     about a recall. Entries are added, never changed. If a doctor later
--     withdraws the follow-up, the entry stays with the patient.
--   * patient_recall_status                     now knows SNOOZED, and that a
--     recall marked completed is COMPLETED.
--   * recall_clinics_with_reminder_work         a waiting WhatsApp reminder is
--     also withdrawn while a recall is snoozed.
--
-- Adds columns and a table and replaces two functions. Changes no existing data.
-- =============================================================================

ALTER TABLE patient_recalls
    ADD COLUMN snoozed_until date,
    ADD COLUMN closed_at     timestamptz,
    ADD COLUMN closed_by     uuid,
    ADD COLUMN closed_note   text,
    ADD CONSTRAINT patient_recalls_clinic_id_id_key UNIQUE (clinic_id, id),
    ADD CONSTRAINT patient_recalls_closed_by_fk
        FOREIGN KEY (clinic_id, closed_by) REFERENCES users (clinic_id, id),
    ADD CONSTRAINT patient_recalls_closed_consistent
        CHECK ((closed_at IS NULL) = (closed_by IS NULL) AND (closed_note IS NULL OR closed_at IS NOT NULL)),
    ADD CONSTRAINT patient_recalls_closed_note_length
        CHECK (closed_note IS NULL OR length(closed_note) <= 500),
    DROP CONSTRAINT patient_recalls_status_valid,
    ADD CONSTRAINT patient_recalls_status_valid
        CHECK (status IN ('UPCOMING', 'DUE_TODAY', 'OVERDUE', 'SNOOZED', 'BOOKED', 'COMPLETED'));

CREATE TABLE patient_recall_contacts (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    clinic_id    uuid        NOT NULL REFERENCES clinics (id),
    patient_id   uuid        NOT NULL,
    recall_id    uuid,       -- null once the follow-up has been withdrawn
    channel      text        NOT NULL,
    outcome      text        NOT NULL,
    note         text,
    contacted_by uuid        NOT NULL,
    contacted_at timestamptz NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT patient_recall_contacts_patient_fk
        FOREIGN KEY (clinic_id, patient_id) REFERENCES patients (clinic_id, id),
    CONSTRAINT patient_recall_contacts_recall_fk
        FOREIGN KEY (clinic_id, recall_id) REFERENCES patient_recalls (clinic_id, id)
        ON DELETE SET NULL (recall_id),
    CONSTRAINT patient_recall_contacts_contacted_by_fk
        FOREIGN KEY (clinic_id, contacted_by) REFERENCES users (clinic_id, id),
    CONSTRAINT patient_recall_contacts_channel_valid
        CHECK (channel IN ('PHONE', 'WHATSAPP', 'SMS', 'IN_PERSON')),
    CONSTRAINT patient_recall_contacts_outcome_valid
        CHECK (outcome IN ('WILL_COME', 'CALL_BACK', 'NO_ANSWER', 'DECLINED', 'WRONG_NUMBER')),
    CONSTRAINT patient_recall_contacts_note_length CHECK (note IS NULL OR length(note) <= 500)
);

CREATE INDEX patient_recall_contacts_recall_idx
    ON patient_recall_contacts (clinic_id, recall_id, contacted_at DESC);
CREATE INDEX patient_recall_contacts_patient_idx
    ON patient_recall_contacts (clinic_id, patient_id, contacted_at DESC);

-- A log: entries are added, never changed or deleted.
GRANT SELECT, INSERT ON patient_recall_contacts TO clinicpilot_app;

ALTER TABLE patient_recall_contacts ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON patient_recall_contacts
    USING (clinic_id = current_clinic_id())
    WITH CHECK (clinic_id = current_clinic_id());

-- Where a patient stands on one recall, as of p_today (the clinic's date).
--
--   COMPLETED   marked completed by staff, or the patient had a completed
--               visit after the visit that asked for the follow-up
--   BOOKED      otherwise, they have an appointment after that visit that is
--               booked or under way
--   SNOOZED     otherwise, the recall is put aside until a later date
--   OVERDUE     otherwise, the follow-up date has passed
--   DUE_TODAY   otherwise, the follow-up date is today
--   UPCOMING    otherwise
CREATE OR REPLACE FUNCTION patient_recall_status(p_recall patient_recalls, p_today date)
    RETURNS text
    LANGUAGE sql STABLE
    SET search_path = public, pg_temp AS
$$
    SELECT CASE
        WHEN p_recall.closed_at IS NOT NULL THEN 'COMPLETED'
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
        WHEN p_recall.snoozed_until > p_today THEN 'SNOOZED'
        WHEN p_recall.follow_up_date < p_today THEN 'OVERDUE'
        WHEN p_recall.follow_up_date = p_today THEN 'DUE_TODAY'
        ELSE 'UPCOMING'
    END
$$;

-- As in V12, with SNOOZED added to the reminders to withdraw.
CREATE OR REPLACE FUNCTION recall_clinics_with_reminder_work(p_now timestamptz, p_send_time time, p_zone text)
    RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
    SELECT DISTINCT r.clinic_id
    FROM patient_recalls r
    JOIN notifications n
      ON n.clinic_id = r.clinic_id AND n.appointment_id = r.appointment_id
     AND n.type = 'FOLLOW_UP' AND n.status = 'PENDING'
    WHERE r.status IN ('BOOKED', 'COMPLETED', 'SNOOZED')
    UNION
    SELECT DISTINCT r.clinic_id
    FROM patient_recalls r
    JOIN patients p ON p.clinic_id = r.clinic_id AND p.id = r.patient_id
    WHERE r.status IN ('UPCOMING', 'DUE_TODAY')
      AND p.whatsapp_opt_in AND p.deleted_at IS NULL
      AND patient_recall_reminder_at(r, p_send_time, p_zone) > p_now
      AND NOT EXISTS (SELECT 1 FROM notifications n
                      WHERE n.clinic_id = r.clinic_id AND n.appointment_id = r.appointment_id
                        AND n.type = 'FOLLOW_UP' AND n.status <> 'CANCELLED')
$$;
