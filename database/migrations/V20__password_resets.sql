-- =============================================================================
-- ClinicPilot V20: "Forgot password"
--
--   * password_resets   a code emailed to a user who cannot sign in. It is
--     used once, for a few minutes, and only ever stored as a hash.
--
-- Only adds to the schema; no existing row is changed.
-- =============================================================================

CREATE TABLE IF NOT EXISTS password_resets (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    clinic_id       uuid        NOT NULL,
    user_id         uuid        NOT NULL,
    code_hash       text        NOT NULL,   -- bcrypt of the emailed code
    code_expires_at timestamptz NOT NULL,
    code_attempts   integer     NOT NULL DEFAULT 0,
    closed_at       timestamptz,            -- the password was changed
    created_at      timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT password_resets_user_fk FOREIGN KEY (clinic_id, user_id) REFERENCES users (clinic_id, id)
);

CREATE INDEX IF NOT EXISTS password_resets_user_idx ON password_resets (user_id, created_at);
CREATE INDEX IF NOT EXISTS password_resets_created_idx ON password_resets (created_at);

-- DELETE is for old codes, which are of no further use.
GRANT SELECT, INSERT, UPDATE, DELETE ON password_resets TO clinicpilot_app;

-- Reachable while no clinic is set (nobody is signed in yet), or as the user's
-- own clinic. A signed-in clinic never sees another's.
ALTER TABLE password_resets ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS password_reset_isolation ON password_resets;
CREATE POLICY password_reset_isolation ON password_resets
    USING (current_clinic_id() IS NULL OR clinic_id = current_clinic_id())
    WITH CHECK (current_clinic_id() IS NULL OR clinic_id = current_clinic_id());
