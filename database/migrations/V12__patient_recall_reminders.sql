-- =============================================================================
-- ClinicPilot V12: patient recall reminders (stage 4: WhatsApp reminders)
--
-- Recall reminders are ordinary rows in the existing notifications table
-- (type FOLLOW_UP, tied to the visit that asked for the follow-up), so they
-- use the existing sending job, retries, consent check, delivery reports and
-- message history. This migration adds only what the recall job needs to
-- decide which clinics have reminder work:
--
--   * patient_recall_reminder_at(...)      when a recall's reminder is due to
--     go out: the chosen number of days before the follow-up date, at the
--     clinic's send time.
--   * recall_clinics_with_reminder_work    which clinics have a reminder to
--     queue or to withdraw, in the style of the V7 and V11 functions:
--     owner's rights, returns clinic ids only.
--
-- Adds two functions. Creates no table or column and changes no data.
-- OR REPLACE, so it also applies where the script was already run by hand.
-- =============================================================================

CREATE OR REPLACE FUNCTION patient_recall_reminder_at(p_recall patient_recalls, p_send_time time, p_zone text)
    RETURNS timestamptz
    LANGUAGE sql IMMUTABLE AS
$$
    SELECT ((p_recall.follow_up_date - p_recall.reminder_days_before) + p_send_time) AT TIME ZONE p_zone
$$;

GRANT EXECUTE ON FUNCTION patient_recall_reminder_at(patient_recalls, time, text) TO clinicpilot_app;

-- A clinic has reminder work when either:
--   * a reminder is waiting to go out for a patient who has since booked or
--     come back (it is withdrawn), or
--   * a patient who has agreed to WhatsApp messages and is still expected has
--     no reminder for a send time that is still ahead (one is queued).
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
    WHERE r.status IN ('BOOKED', 'COMPLETED')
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

REVOKE ALL ON FUNCTION recall_clinics_with_reminder_work(timestamptz, time, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION recall_clinics_with_reminder_work(timestamptz, time, text) TO clinicpilot_app;
