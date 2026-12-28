-- =============================================================================
-- ClinicPilot V4: per-clinic duplicate patient policy
--
-- Decides what counts as a duplicate when a patient is registered or edited:
--   NONE            no check
--   NAME_AND_PHONE  same phone and same name (default; families sharing one
--                   phone can still each be registered)
--   PHONE           same phone, whatever the name (one patient per number)
-- =============================================================================

ALTER TABLE clinics
    ADD COLUMN patient_duplicate_policy text NOT NULL DEFAULT 'NAME_AND_PHONE',
    ADD CONSTRAINT clinics_duplicate_policy_valid
        CHECK (patient_duplicate_policy IN ('NONE', 'NAME_AND_PHONE', 'PHONE'));
