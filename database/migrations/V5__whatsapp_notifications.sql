-- =============================================================================
-- ClinicPilot V5: WhatsApp notifications
--
--   * A third message type: APPOINTMENT_CONFIRMATION.
--   * A follow-up date on the visit itself, so a follow-up reminder does not
--     have to wait for the prescription module.
--   * One live message of each type per appointment (was: reminders only).
--   * Functions for the two jobs that run before a clinic is known:
--     opting a phone number out when the patient replies STOP, and closing
--     messages left mid-send by a crash.
-- =============================================================================

-- Follow-up date, set when the visit is completed --------------------------------

ALTER TABLE appointments
    ADD COLUMN follow_up_date date,
    ADD CONSTRAINT appointments_follow_up_after_visit
        CHECK (follow_up_date IS NULL OR follow_up_date > appointment_date);

-- Message types ------------------------------------------------------------------

ALTER TABLE notifications
    DROP CONSTRAINT notifications_type_valid,
    DROP CONSTRAINT notifications_source_present;

ALTER TABLE notifications
    ADD CONSTRAINT notifications_type_valid
        CHECK (type IN ('APPOINTMENT_CONFIRMATION', 'APPOINTMENT_REMINDER', 'FOLLOW_UP')),
    -- Confirmations and reminders belong to an appointment. A follow-up
    -- belongs to the visit or the prescription that set the follow-up date.
    ADD CONSTRAINT notifications_source_present CHECK (
        (type IN ('APPOINTMENT_CONFIRMATION', 'APPOINTMENT_REMINDER') AND appointment_id IS NOT NULL)
        OR (type = 'FOLLOW_UP' AND (appointment_id IS NOT NULL OR prescription_id IS NOT NULL)));

-- Duplicate prevention -----------------------------------------------------------
-- At most one live message of each type per appointment. A retry reuses the
-- row; only a cancelled message makes room for a new one.

DROP INDEX notifications_one_reminder_per_appointment_key;

CREATE UNIQUE INDEX notifications_one_per_appointment_and_type_key
    ON notifications (clinic_id, appointment_id, type)
    WHERE appointment_id IS NOT NULL AND status <> 'CANCELLED';

-- Finding messages left in SENDING by a crash (runs across clinics).
CREATE INDEX notifications_sending_idx ON notifications (last_attempt_at)
    WHERE status = 'SENDING';

-- Opt-out by reply ---------------------------------------------------------------
-- The patient replied STOP to the clinic's WhatsApp number. The number is
-- shared by all clinics, so consent is withdrawn for every patient record
-- with that phone, and messages not yet sent are cancelled. Returns the
-- number of patient records changed.

CREATE FUNCTION notification_opt_out_phone(p_phone text) RETURNS integer
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
DECLARE
    changed integer;
BEGIN
    WITH opted_out AS (
        UPDATE patients
        SET whatsapp_opt_in = false,
            whatsapp_opt_in_at = NULL
        WHERE phone = p_phone
          AND whatsapp_opt_in
          AND deleted_at IS NULL
        RETURNING id, clinic_id
    ),
    logged AS (
        INSERT INTO audit_logs (clinic_id, user_id, action, entity_type, entity_id, old_value, new_value)
        SELECT clinic_id, NULL, 'PATIENT_WHATSAPP_OPT_OUT', 'PATIENT', id,
               '{"whatsappOptIn": true}'::jsonb,
               '{"whatsappOptIn": false, "source": "WHATSAPP_REPLY"}'::jsonb
        FROM opted_out
    )
    SELECT count(*) INTO changed FROM opted_out;

    UPDATE notifications n
    SET status = 'CANCELLED',
        error_message = 'Patient opted out by replying on WhatsApp'
    WHERE n.status = 'PENDING'
      AND n.patient_id IN (SELECT p.id FROM patients p WHERE p.phone = p_phone);

    RETURN changed;
END;
$$;

-- Crash recovery -----------------------------------------------------------------
-- A message still in SENDING long after its attempt started was interrupted.
-- Whether WhatsApp received it is unknown, so it is not sent again
-- automatically (that could message the patient twice); it is marked failed
-- and staff can retry it from the history screen.

CREATE FUNCTION notification_fail_interrupted(p_started_before timestamptz) RETURNS integer
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
DECLARE
    changed integer;
BEGIN
    UPDATE notifications
    SET status = 'FAILED',
        error_code = 'INTERRUPTED',
        error_message = 'Sending was interrupted and the outcome is unknown. Retry if the patient did not receive it.'
    WHERE status = 'SENDING'
      AND last_attempt_at < p_started_before;
    GET DIAGNOSTICS changed = ROW_COUNT;
    RETURN changed;
END;
$$;

REVOKE ALL ON FUNCTION
    notification_opt_out_phone(text),
    notification_fail_interrupted(timestamptz)
    FROM PUBLIC;

GRANT EXECUTE ON FUNCTION
    notification_opt_out_phone(text),
    notification_fail_interrupted(timestamptz)
    TO clinicpilot_app;
