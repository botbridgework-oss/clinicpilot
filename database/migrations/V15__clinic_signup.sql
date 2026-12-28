-- =============================================================================
-- ClinicPilot V15: a doctor registers their own clinic
--
--   * clinics.speciality, clinics.consultation_fee   asked for at registration;
--     NULL for clinics that existed before.
--   * clinic_signups   a registration in progress. It exists before the clinic
--     does, so it is not a clinic-owned record: clinic_id is the id the clinic
--     WILL get, chosen up front, and therefore has no foreign key. The clinic,
--     its owner and their hours are created only once the email is verified.
--   * signup_account_exists   duplicate check across clinics, answering
--     yes/no and nothing else.
--
-- Only adds to the schema; no existing row is changed.
-- =============================================================================

ALTER TABLE clinics
    ADD COLUMN speciality       text,
    ADD COLUMN consultation_fee numeric(10,2),
    ADD CONSTRAINT clinics_consultation_fee_nonneg
        CHECK (consultation_fee IS NULL OR consultation_fee >= 0);

CREATE TABLE clinic_signups (
    id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    clinic_id         uuid        NOT NULL DEFAULT gen_random_uuid(),
    full_name         text        NOT NULL,
    email             text        NOT NULL,   -- stored in lower case
    phone             text        NOT NULL,
    password_hash     text,                   -- bcrypt; removed once the login exists
    code_hash         text,                   -- bcrypt of the emailed code
    code_expires_at   timestamptz,
    code_attempts     integer     NOT NULL DEFAULT 0,
    codes_sent        integer     NOT NULL DEFAULT 1,
    last_code_at      timestamptz NOT NULL DEFAULT now(),
    verified_at       timestamptz,
    setup_token_hash  text,                   -- SHA-256; proves who verified the email
    setup_expires_at  timestamptz,
    completed_at      timestamptz,
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT clinic_signups_clinic_key       UNIQUE (clinic_id),
    CONSTRAINT clinic_signups_name_not_blank   CHECK (btrim(full_name) <> ''),
    CONSTRAINT clinic_signups_email_lower      CHECK (email = lower(email)),
    CONSTRAINT clinic_signups_phone_format     CHECK (phone ~ '^\+[1-9][0-9]{7,14}$'),
    CONSTRAINT clinic_signups_password_present CHECK (completed_at IS NOT NULL OR password_hash IS NOT NULL),
    CONSTRAINT clinic_signups_order            CHECK (completed_at IS NULL OR verified_at IS NOT NULL)
);

-- One clinic per email, even when two registrations finish at the same moment.
-- (Mobile numbers are already unique through users_phone_active_key.)
CREATE UNIQUE INDEX clinic_signups_email_completed_key ON clinic_signups (email) WHERE completed_at IS NOT NULL;
CREATE UNIQUE INDEX clinic_signups_setup_token_key ON clinic_signups (setup_token_hash)
    WHERE setup_token_hash IS NOT NULL;
CREATE INDEX clinic_signups_created_idx ON clinic_signups (created_at);

CREATE TRIGGER clinic_signups_set_updated_at BEFORE UPDATE ON clinic_signups
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- DELETE is for abandoned registrations, which hold personal details.
GRANT SELECT, INSERT, UPDATE, DELETE ON clinic_signups TO clinicpilot_app;

-- Reachable while no clinic is set (the public registration steps), or as the
-- clinic being created. A signed-in clinic never sees another's registration.
ALTER TABLE clinic_signups ENABLE ROW LEVEL SECURITY;
CREATE POLICY signup_isolation ON clinic_signups
    USING (current_clinic_id() IS NULL OR clinic_id = current_clinic_id())
    WITH CHECK (current_clinic_id() IS NULL OR clinic_id = current_clinic_id());

CREATE FUNCTION signup_account_exists(p_phone text, p_email text)
    RETURNS TABLE (phone_taken boolean, email_taken boolean)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
    SELECT EXISTS (SELECT 1 FROM users u WHERE u.phone = p_phone AND u.deleted_at IS NULL),
           EXISTS (SELECT 1 FROM users u WHERE lower(u.email) = lower(p_email) AND u.deleted_at IS NULL)
        OR EXISTS (SELECT 1 FROM clinic_signups s WHERE s.email = lower(p_email) AND s.completed_at IS NOT NULL)
$$;

REVOKE ALL ON FUNCTION signup_account_exists(text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION signup_account_exists(text, text) TO clinicpilot_app;
