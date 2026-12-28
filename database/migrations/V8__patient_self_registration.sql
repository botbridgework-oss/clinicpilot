-- =============================================================================
-- ClinicPilot V8: patient self-registration by QR code
--
-- A clinic can hand patients a link (printed as a QR code) to a short form.
-- What a patient submits is only a request: it becomes a patient record when
-- a member of staff confirms it at the front desk.
--
--   * clinics.self_registration_token   the secret part of the clinic's link;
--     NULL while self-registration is switched off. Replacing it makes every
--     printed code stop working.
--   * patient_registration_requests     what patients submitted, per clinic.
--   * self_registration_find_clinic     tenant discovery for the public form,
--     in the style of the V1 functions: owner's rights, returns only the
--     clinic's id and name.
--
-- Adds a column, a table and a function. Changes no existing data.
-- =============================================================================

ALTER TABLE clinics
    ADD COLUMN self_registration_token text,
    ADD CONSTRAINT clinics_self_registration_token_length
        CHECK (self_registration_token IS NULL OR length(self_registration_token) >= 32);

CREATE UNIQUE INDEX clinics_self_registration_token_key ON clinics (self_registration_token)
    WHERE self_registration_token IS NOT NULL;

CREATE TABLE patient_registration_requests (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    clinic_id       uuid        NOT NULL REFERENCES clinics (id),
    full_name       text        NOT NULL,
    phone           text        NOT NULL,
    gender          text        NOT NULL,
    date_of_birth   date,
    age_years       integer,
    address         text,
    city            text,
    pincode         text,
    allergies       text,
    whatsapp_opt_in boolean     NOT NULL DEFAULT false,
    status          text        NOT NULL DEFAULT 'PENDING',
    patient_id      uuid,       -- the patient created when the request was confirmed
    decided_by      uuid,
    decided_at      timestamptz,
    created_at      timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT registration_requests_patient_fk
        FOREIGN KEY (clinic_id, patient_id) REFERENCES patients (clinic_id, id),
    CONSTRAINT registration_requests_decided_by_fk
        FOREIGN KEY (clinic_id, decided_by) REFERENCES users (clinic_id, id),
    CONSTRAINT registration_requests_name_not_blank CHECK (btrim(full_name) <> ''),
    CONSTRAINT registration_requests_phone_format   CHECK (phone ~ '^\+[1-9][0-9]{7,14}$'),
    CONSTRAINT registration_requests_gender_valid   CHECK (gender IN ('MALE', 'FEMALE', 'OTHER')),
    CONSTRAINT registration_requests_age_valid      CHECK (age_years IS NULL OR age_years BETWEEN 0 AND 120),
    CONSTRAINT registration_requests_pincode_format CHECK (pincode IS NULL OR pincode ~ '^[1-9][0-9]{5}$'),
    CONSTRAINT registration_requests_status_valid   CHECK (status IN ('PENDING', 'CONFIRMED', 'REJECTED')),
    CONSTRAINT registration_requests_decided        CHECK (status = 'PENDING' OR decided_at IS NOT NULL),
    CONSTRAINT registration_requests_confirmed_has_patient
        CHECK (status <> 'CONFIRMED' OR patient_id IS NOT NULL)
);

CREATE INDEX registration_requests_clinic_pending_idx
    ON patient_registration_requests (clinic_id, created_at) WHERE status = 'PENDING';

-- Requests are decided, never deleted.
GRANT SELECT, INSERT, UPDATE ON patient_registration_requests TO clinicpilot_app;

ALTER TABLE patient_registration_requests ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON patient_registration_requests
    USING (clinic_id = current_clinic_id())
    WITH CHECK (clinic_id = current_clinic_id());

-- The public form knows only the token. An unknown or switched-off token, or
-- a clinic that is suspended or deleted, returns nothing.
CREATE FUNCTION self_registration_find_clinic(p_token text)
    RETURNS TABLE (clinic_id uuid, clinic_name text)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
    SELECT c.id, c.name
    FROM clinics c
    WHERE c.self_registration_token = p_token
      AND c.status = 'ACTIVE'
      AND c.deleted_at IS NULL
$$;

REVOKE ALL ON FUNCTION self_registration_find_clinic(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION self_registration_find_clinic(text) TO clinicpilot_app;
