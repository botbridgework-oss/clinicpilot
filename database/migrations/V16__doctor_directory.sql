-- =============================================================================
-- ClinicPilot V16: "Find a doctor", a public list of doctors
--
--   * booking_settings.listed    the owner's choice to appear in it. Off for
--     every clinic until its owner switches it on.
--   * public_doctor_directory    searches across clinics with the owner's
--     rights, and returns only what a clinic agreed to show: its doctors'
--     names, qualifications and speciality, its name and address, and its
--     booking link. Never a doctor's phone or email, and nothing on patients.
--
-- Only adds to the schema; no existing row is changed.
-- =============================================================================

ALTER TABLE booking_settings ADD COLUMN listed boolean NOT NULL DEFAULT false;

-- p_words: lower-case words that must all be found somewhere in the entry.
CREATE FUNCTION public_doctor_directory(p_words text[], p_limit integer)
    RETURNS TABLE (doctor_id uuid, doctor_name text, qualification text, speciality text,
                   clinic_name text, address text, city text, state text, booking_token text)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
    SELECT u.id, u.full_name, u.qualification, coalesce(nullif(btrim(u.specialization), ''), c.speciality),
           c.name, c.address_line1, c.city, c.state, c.self_registration_token
    FROM booking_settings s
    JOIN clinics c ON c.id = s.clinic_id
    JOIN users u ON u.clinic_id = c.id
    WHERE s.enabled AND s.listed
      AND c.status = 'ACTIVE' AND c.deleted_at IS NULL AND c.self_registration_token IS NOT NULL
      AND u.role = 'DOCTOR' AND u.active AND u.deleted_at IS NULL
      AND NOT EXISTS (
          SELECT 1 FROM unnest(p_words) AS word
          WHERE position(word IN lower(concat_ws(' ', u.full_name, u.qualification, u.specialization, c.speciality,
                                                 c.name, c.address_line1, c.city, c.state, c.pincode))) = 0)
    ORDER BY lower(u.full_name), u.id
    LIMIT least(p_limit, 50)
$$;

REVOKE ALL ON FUNCTION public_doctor_directory(text[], integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public_doctor_directory(text[], integer) TO clinicpilot_app;
