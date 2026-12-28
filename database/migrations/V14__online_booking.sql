-- =============================================================================
-- ClinicPilot V14: online appointment booking
--
-- Patients can book a time themselves from the clinic's existing QR code or
-- link (clinics.self_registration_token). The booking is an ordinary row in
-- appointments; the index appointments_live_slot_key (V2) still guarantees
-- that a doctor's slot is held once, however it was booked.
--
--   * appointments.booking_source    RECEPTION, QR or DIRECT_LINK. Everything
--     booked until now was booked at the reception.
--   * booking_settings               per clinic; no row means switched off.
--   * online_bookings                one row per online booking: what the
--     person typed, and the hash of the private link they manage it with.
--   * booking_change_requests        a patient asking to cancel or move a
--     booking. The front desk decides.
--   * online_booking_find_clinic     tenant discovery for the private link, in
--     the style of the V8 function: owner's rights, returns a clinic id only.
--
-- Adds a column, three tables and a function. Changes no existing data.
-- =============================================================================

ALTER TABLE appointments
    ADD COLUMN booking_source text NOT NULL DEFAULT 'RECEPTION',
    ADD CONSTRAINT appointments_booking_source_valid
        CHECK (booking_source IN ('RECEPTION', 'QR', 'DIRECT_LINK'));

CREATE TABLE booking_settings (
    clinic_id          uuid PRIMARY KEY REFERENCES clinics (id),
    enabled            boolean     NOT NULL DEFAULT false,
    max_days_ahead     integer     NOT NULL DEFAULT 30,
    min_notice_minutes integer     NOT NULL DEFAULT 60,
    updated_by         uuid,
    created_at         timestamptz NOT NULL DEFAULT now(),
    updated_at         timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT booking_settings_updated_by_fk
        FOREIGN KEY (clinic_id, updated_by) REFERENCES users (clinic_id, id),
    CONSTRAINT booking_settings_days_valid   CHECK (max_days_ahead BETWEEN 1 AND 90),
    CONSTRAINT booking_settings_notice_valid CHECK (min_notice_minutes BETWEEN 0 AND 10080)
);

CREATE TRIGGER booking_settings_set_updated_at BEFORE UPDATE ON booking_settings
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE online_bookings (
    id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    clinic_id         uuid        NOT NULL REFERENCES clinics (id),
    appointment_id    uuid        NOT NULL,   -- the current one; moves on when it is rescheduled
    booked_name       text        NOT NULL,
    booked_phone      text        NOT NULL,
    manage_token_hash text        NOT NULL,   -- SHA-256; the link itself is never stored
    created_at        timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT online_bookings_clinic_id_id_key UNIQUE (clinic_id, id),
    CONSTRAINT online_bookings_appointment_key  UNIQUE (clinic_id, appointment_id),
    CONSTRAINT online_bookings_token_key        UNIQUE (manage_token_hash),
    CONSTRAINT online_bookings_appointment_fk
        FOREIGN KEY (clinic_id, appointment_id) REFERENCES appointments (clinic_id, id),
    CONSTRAINT online_bookings_name_not_blank CHECK (btrim(booked_name) <> ''),
    CONSTRAINT online_bookings_phone_format   CHECK (booked_phone ~ '^\+[1-9][0-9]{7,14}$'),
    CONSTRAINT online_bookings_hash_format    CHECK (manage_token_hash ~ '^[0-9a-f]{64}$')
);

-- The limits on how many bookings are taken, per clinic and per number.
CREATE INDEX online_bookings_clinic_created_idx ON online_bookings (clinic_id, created_at);
CREATE INDEX online_bookings_clinic_phone_idx ON online_bookings (clinic_id, booked_phone);

CREATE TABLE booking_change_requests (
    id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    clinic_id          uuid        NOT NULL REFERENCES clinics (id),
    online_booking_id  uuid        NOT NULL,
    appointment_id     uuid        NOT NULL,   -- the appointment to cancel or move
    type               text        NOT NULL,
    requested_date     date,
    requested_time     time,
    note               text,
    status             text        NOT NULL DEFAULT 'PENDING',
    new_appointment_id uuid,                   -- what an accepted move was booked as
    decided_by         uuid,
    decided_at         timestamptz,
    created_at         timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT booking_change_requests_booking_fk
        FOREIGN KEY (clinic_id, online_booking_id) REFERENCES online_bookings (clinic_id, id),
    CONSTRAINT booking_change_requests_appointment_fk
        FOREIGN KEY (clinic_id, appointment_id) REFERENCES appointments (clinic_id, id),
    CONSTRAINT booking_change_requests_new_appointment_fk
        FOREIGN KEY (clinic_id, new_appointment_id) REFERENCES appointments (clinic_id, id),
    CONSTRAINT booking_change_requests_decided_by_fk
        FOREIGN KEY (clinic_id, decided_by) REFERENCES users (clinic_id, id),
    CONSTRAINT booking_change_requests_type_valid   CHECK (type IN ('CANCEL', 'RESCHEDULE')),
    CONSTRAINT booking_change_requests_status_valid CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED')),
    CONSTRAINT booking_change_requests_time_given
        CHECK ((type = 'RESCHEDULE') = (requested_date IS NOT NULL AND requested_time IS NOT NULL)),
    CONSTRAINT booking_change_requests_decided CHECK ((status = 'PENDING') = (decided_at IS NULL)),
    CONSTRAINT booking_change_requests_note_length CHECK (note IS NULL OR length(note) <= 300)
);

-- One open request per booking.
CREATE UNIQUE INDEX booking_change_requests_one_pending_key
    ON booking_change_requests (clinic_id, online_booking_id) WHERE status = 'PENDING';
CREATE INDEX booking_change_requests_booking_idx
    ON booking_change_requests (clinic_id, online_booking_id, created_at DESC);

-- Nothing here is ever deleted.
GRANT SELECT, INSERT, UPDATE ON booking_settings, online_bookings, booking_change_requests TO clinicpilot_app;

ALTER TABLE booking_settings ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON booking_settings
    USING (clinic_id = current_clinic_id()) WITH CHECK (clinic_id = current_clinic_id());
ALTER TABLE online_bookings ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON online_bookings
    USING (clinic_id = current_clinic_id()) WITH CHECK (clinic_id = current_clinic_id());
ALTER TABLE booking_change_requests ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON booking_change_requests
    USING (clinic_id = current_clinic_id()) WITH CHECK (clinic_id = current_clinic_id());

CREATE FUNCTION online_booking_find_clinic(p_token_hash text)
    RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
    SELECT b.clinic_id
    FROM online_bookings b
    JOIN clinics c ON c.id = b.clinic_id
    WHERE b.manage_token_hash = p_token_hash
      AND c.status = 'ACTIVE'
      AND c.deleted_at IS NULL
$$;

REVOKE ALL ON FUNCTION online_booking_find_clinic(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION online_booking_find_clinic(text) TO clinicpilot_app;
