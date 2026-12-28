-- =============================================================================
-- ClinicPilot V2: indexes
--
-- Every tenant index leads with clinic_id, because every query is scoped to
-- one clinic. That also makes a separate single-column clinic_id index on
-- each table redundant. Primary keys and the UNIQUE constraints declared in
-- V1 already have their own indexes and are not repeated here.
-- =============================================================================

-- users ------------------------------------------------------------------------
-- The phone number is the login identifier, so it is unique across the platform.
CREATE UNIQUE INDEX users_phone_active_key ON users (phone) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX users_clinic_email_active_key ON users (clinic_id, lower(email))
    WHERE email IS NOT NULL AND deleted_at IS NULL;
-- Exactly one owner per clinic at a time.
CREATE UNIQUE INDEX users_one_owner_per_clinic_key ON users (clinic_id)
    WHERE is_owner AND deleted_at IS NULL;
CREATE INDEX users_clinic_role_idx ON users (clinic_id, role) WHERE deleted_at IS NULL;

-- refresh_tokens ---------------------------------------------------------------
CREATE INDEX refresh_tokens_clinic_user_idx ON refresh_tokens (clinic_id, user_id);
CREATE INDEX refresh_tokens_expires_at_idx ON refresh_tokens (expires_at);

-- doctor_schedules -------------------------------------------------------------
CREATE UNIQUE INDEX doctor_schedules_doctor_day_start_key
    ON doctor_schedules (clinic_id, doctor_id, weekday, start_time);

-- patients ---------------------------------------------------------------------
CREATE INDEX patients_clinic_phone_idx ON patients (clinic_id, phone) WHERE deleted_at IS NULL;
-- Prefix search on name: lower(full_name) LIKE 'ram%'.
CREATE INDEX patients_clinic_name_idx ON patients (clinic_id, lower(full_name) text_pattern_ops)
    WHERE deleted_at IS NULL;
-- New registrations per day, for the daily report.
CREATE INDEX patients_clinic_created_at_idx ON patients (clinic_id, created_at);

-- appointments -----------------------------------------------------------------
-- Day view and queue: one clinic, one date, optionally one doctor.
CREATE INDEX appointments_clinic_date_doctor_idx
    ON appointments (clinic_id, appointment_date, doctor_id);
-- A patient's visit history, newest first.
CREATE INDEX appointments_clinic_patient_date_idx
    ON appointments (clinic_id, patient_id, appointment_date DESC);
-- A doctor's slot can hold only one live booking.
CREATE UNIQUE INDEX appointments_live_slot_key
    ON appointments (clinic_id, doctor_id, appointment_date, slot_time)
    WHERE slot_time IS NOT NULL AND status NOT IN ('CANCELLED', 'NO_SHOW');

-- prescriptions ----------------------------------------------------------------
CREATE UNIQUE INDEX prescriptions_appointment_key ON prescriptions (clinic_id, appointment_id);
CREATE INDEX prescriptions_clinic_patient_created_idx
    ON prescriptions (clinic_id, patient_id, created_at DESC);
CREATE INDEX prescriptions_clinic_doctor_idx ON prescriptions (clinic_id, doctor_id);
-- Follow-ups due, for scheduling reminders.
CREATE INDEX prescriptions_clinic_follow_up_idx ON prescriptions (clinic_id, follow_up_date)
    WHERE follow_up_date IS NOT NULL;

-- prescription_items -----------------------------------------------------------
CREATE INDEX prescription_items_prescription_idx
    ON prescription_items (clinic_id, prescription_id, sort_order);

-- medicine_catalog -------------------------------------------------------------
CREATE UNIQUE INDEX medicine_catalog_clinic_name_active_key
    ON medicine_catalog (clinic_id, lower(name)) WHERE deleted_at IS NULL;
-- Autocomplete: lower(name) LIKE 'para%'.
CREATE INDEX medicine_catalog_clinic_name_prefix_idx
    ON medicine_catalog (clinic_id, lower(name) text_pattern_ops) WHERE deleted_at IS NULL;

-- payments ---------------------------------------------------------------------
-- Daily revenue: live payments in a time range.
CREATE INDEX payments_clinic_paid_at_idx ON payments (clinic_id, paid_at) WHERE voided_at IS NULL;
CREATE INDEX payments_clinic_appointment_idx ON payments (clinic_id, appointment_id);
CREATE INDEX payments_clinic_patient_idx ON payments (clinic_id, patient_id);

-- notifications ----------------------------------------------------------------
-- Scheduler: which clinics have reminders due (runs across clinics).
CREATE INDEX notifications_pending_due_idx ON notifications (scheduled_at, clinic_id)
    WHERE status = 'PENDING';
-- Reminder log screen.
CREATE INDEX notifications_clinic_status_scheduled_idx
    ON notifications (clinic_id, status, scheduled_at);
CREATE INDEX notifications_clinic_patient_idx ON notifications (clinic_id, patient_id);
CREATE INDEX notifications_clinic_prescription_idx ON notifications (clinic_id, prescription_id)
    WHERE prescription_id IS NOT NULL;
-- Webhook lookups; the id is issued by WhatsApp and is unique.
CREATE UNIQUE INDEX notifications_wa_message_id_key ON notifications (wa_message_id)
    WHERE wa_message_id IS NOT NULL;
-- One live reminder per appointment; a retry reuses the row.
CREATE UNIQUE INDEX notifications_one_reminder_per_appointment_key
    ON notifications (clinic_id, appointment_id)
    WHERE type = 'APPOINTMENT_REMINDER' AND status <> 'CANCELLED';

-- audit_logs -------------------------------------------------------------------
CREATE INDEX audit_logs_clinic_created_at_idx ON audit_logs (clinic_id, created_at DESC);
CREATE INDEX audit_logs_clinic_entity_idx ON audit_logs (clinic_id, entity_type, entity_id);
CREATE INDEX audit_logs_clinic_user_idx ON audit_logs (clinic_id, user_id) WHERE user_id IS NOT NULL;
