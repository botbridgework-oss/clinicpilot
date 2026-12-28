-- =============================================================================
-- ClinicPilot V10: patient recalls (stage 1: recording the follow-up)
--
-- When a doctor ends a consultation and asks the patient to come back, the
-- follow-up is recorded as a recall: when, any instructions, and how long
-- before the date the patient would like to be reminded.
--
--   * patient_recalls            one row per consultation that needs a
--     follow-up. A consultation with no follow-up has no row.
--   * prescriptions.follow_up_instructions / follow_up_reminder_days
--     hold what the doctor entered while the prescription is still a draft;
--     the recall is created from them when the prescription is signed.
--
-- Adds a table and two columns. Changes no existing data. Nothing here sends
-- a message: scheduling and reminders are a later stage.
-- =============================================================================

ALTER TABLE prescriptions
    ADD COLUMN follow_up_instructions  text,
    ADD COLUMN follow_up_reminder_days integer,
    ADD CONSTRAINT prescriptions_follow_up_instructions_length
        CHECK (follow_up_instructions IS NULL OR length(follow_up_instructions) <= 500),
    ADD CONSTRAINT prescriptions_follow_up_reminder_days_valid
        CHECK (follow_up_reminder_days IS NULL OR follow_up_reminder_days BETWEEN 0 AND 2);

CREATE TABLE patient_recalls (
    id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    clinic_id            uuid        NOT NULL REFERENCES clinics (id),
    patient_id           uuid        NOT NULL,
    doctor_id            uuid        NOT NULL,
    appointment_id       uuid        NOT NULL,   -- the consultation that asked for the follow-up
    follow_up_date       date        NOT NULL,
    instructions         text,
    reminder_days_before integer     NOT NULL DEFAULT 1,   -- 0 = on the follow-up date
    created_by           uuid        NOT NULL,
    updated_by           uuid        NOT NULL,
    created_at           timestamptz NOT NULL DEFAULT now(),
    updated_at           timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT patient_recalls_patient_fk
        FOREIGN KEY (clinic_id, patient_id) REFERENCES patients (clinic_id, id),
    CONSTRAINT patient_recalls_doctor_fk
        FOREIGN KEY (clinic_id, doctor_id) REFERENCES users (clinic_id, id),
    CONSTRAINT patient_recalls_appointment_fk
        FOREIGN KEY (clinic_id, appointment_id) REFERENCES appointments (clinic_id, id),
    CONSTRAINT patient_recalls_created_by_fk
        FOREIGN KEY (clinic_id, created_by) REFERENCES users (clinic_id, id),
    CONSTRAINT patient_recalls_updated_by_fk
        FOREIGN KEY (clinic_id, updated_by) REFERENCES users (clinic_id, id),
    -- One recall per consultation: a second save changes the first.
    CONSTRAINT patient_recalls_one_per_appointment UNIQUE (clinic_id, appointment_id),
    CONSTRAINT patient_recalls_instructions_length
        CHECK (instructions IS NULL OR length(instructions) <= 500),
    CONSTRAINT patient_recalls_reminder_days_valid CHECK (reminder_days_before BETWEEN 0 AND 2)
);

-- Recalls falling due, and a patient's recalls.
CREATE INDEX patient_recalls_clinic_date_idx ON patient_recalls (clinic_id, follow_up_date);
CREATE INDEX patient_recalls_clinic_patient_idx ON patient_recalls (clinic_id, patient_id);

CREATE TRIGGER patient_recalls_set_updated_at BEFORE UPDATE ON patient_recalls
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- A doctor can withdraw a follow-up, which removes the recall.
GRANT SELECT, INSERT, UPDATE, DELETE ON patient_recalls TO clinicpilot_app;

ALTER TABLE patient_recalls ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON patient_recalls
    USING (clinic_id = current_clinic_id())
    WITH CHECK (clinic_id = current_clinic_id());
