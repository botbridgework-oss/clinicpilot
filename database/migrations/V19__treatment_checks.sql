-- =============================================================================
-- ClinicPilot V19: the "did you get better?" check
--
-- The day after a short course of medicine ends, the patient is asked on
-- WhatsApp how they feel. They answer Better, Same or Worse on a private page.
--
--   * clinics.treatment_checks_enabled   the owner's switch; off for everyone.
--   * notifications                      one more message type. Sending,
--     consent, STOP, retries and history are the existing ones.
--   * treatment_checks                   one row per visit: the hash of the
--     private link, the answer, and who followed it up.
--   * treatment_check_find_clinic        tenant discovery for the private link,
--     in the style of V14: owner's rights, returns a clinic id only.
--
-- Changes no existing row. The two constraints are replaced by wider ones.
--
-- Safe to run on a database that already has all of it: it was once applied
-- by hand, outside Flyway, so every step allows for what is already there.
-- =============================================================================

ALTER TABLE clinics ADD COLUMN IF NOT EXISTS treatment_checks_enabled boolean NOT NULL DEFAULT false;

ALTER TABLE notifications
    DROP CONSTRAINT IF EXISTS notifications_type_valid,
    DROP CONSTRAINT IF EXISTS notifications_source_present;

ALTER TABLE notifications
    ADD CONSTRAINT notifications_type_valid
        CHECK (type IN ('APPOINTMENT_CONFIRMATION', 'APPOINTMENT_REMINDER', 'FOLLOW_UP', 'TREATMENT_CHECK')),
    ADD CONSTRAINT notifications_source_present CHECK (
        (type IN ('APPOINTMENT_CONFIRMATION', 'APPOINTMENT_REMINDER', 'TREATMENT_CHECK') AND appointment_id IS NOT NULL)
        OR (type = 'FOLLOW_UP' AND (appointment_id IS NOT NULL OR prescription_id IS NOT NULL)));

CREATE TABLE IF NOT EXISTS treatment_checks (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    clinic_id      uuid        NOT NULL REFERENCES clinics (id),
    appointment_id uuid        NOT NULL,
    patient_id     uuid        NOT NULL,
    doctor_id      uuid        NOT NULL,
    ask_on         date        NOT NULL,   -- the day after the course ends
    token_hash     text        NOT NULL,   -- SHA-256 of the private link's token
    answer         text,
    answered_at    timestamptz,
    handled_by     uuid,
    handled_at     timestamptz,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT treatment_checks_visit_key UNIQUE (clinic_id, appointment_id),
    CONSTRAINT treatment_checks_token_key UNIQUE (token_hash),
    CONSTRAINT treatment_checks_visit_fk
        FOREIGN KEY (clinic_id, appointment_id, patient_id) REFERENCES appointments (clinic_id, id, patient_id),
    CONSTRAINT treatment_checks_doctor_fk
        FOREIGN KEY (clinic_id, doctor_id) REFERENCES users (clinic_id, id),
    CONSTRAINT treatment_checks_handled_by_fk
        FOREIGN KEY (clinic_id, handled_by) REFERENCES users (clinic_id, id),
    CONSTRAINT treatment_checks_hash_format CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT treatment_checks_answer_valid CHECK (answer IN ('BETTER', 'SAME', 'WORSE')),
    CONSTRAINT treatment_checks_answer_time CHECK ((answer IS NULL) = (answered_at IS NULL)),
    CONSTRAINT treatment_checks_handled_time CHECK ((handled_by IS NULL) = (handled_at IS NULL)),
    CONSTRAINT treatment_checks_handled_after_answer CHECK (handled_at IS NULL OR answer IS NOT NULL)
);

CREATE INDEX IF NOT EXISTS treatment_checks_answered_idx ON treatment_checks (clinic_id, answered_at) WHERE answer IS NOT NULL;

CREATE OR REPLACE TRIGGER treatment_checks_set_updated_at BEFORE UPDATE ON treatment_checks
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Nothing here is ever deleted.
GRANT SELECT, INSERT, UPDATE ON treatment_checks TO clinicpilot_app;

ALTER TABLE treatment_checks ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation ON treatment_checks;
CREATE POLICY tenant_isolation ON treatment_checks
    USING (clinic_id = current_clinic_id()) WITH CHECK (clinic_id = current_clinic_id());

CREATE OR REPLACE FUNCTION treatment_check_find_clinic(p_token_hash text)
    RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
    SELECT t.clinic_id
    FROM treatment_checks t
    JOIN clinics c ON c.id = t.clinic_id
    WHERE t.token_hash = p_token_hash
      AND c.status = 'ACTIVE'
      AND c.deleted_at IS NULL
$$;

REVOKE ALL ON FUNCTION treatment_check_find_clinic(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION treatment_check_find_clinic(text) TO clinicpilot_app;
