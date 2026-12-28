-- =============================================================================
-- ClinicPilot V6: what a visit was billed
--
-- The amount charged for a visit, in INR. NULL means "not billed yet", which
-- is different from a free visit (0.00). What has actually been received is
-- never stored here: it is always the sum of the visit's payment records
-- that have not been voided.
-- =============================================================================

ALTER TABLE appointments
    ADD COLUMN billed_amount numeric(10,2),
    ADD CONSTRAINT appointments_billed_amount_nonneg CHECK (billed_amount IS NULL OR billed_amount >= 0);

-- Payments received in a period, across the clinic (the report's "collected").
-- V2 already indexes payments by (clinic_id, paid_at) for live payments and by
-- (clinic_id, appointment_id), which is what the report and the bill need.
