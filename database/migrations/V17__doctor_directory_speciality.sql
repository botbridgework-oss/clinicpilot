-- =============================================================================
-- ClinicPilot V17: choosing a speciality in "Find a doctor"
--
-- The directory search of V16 with one more argument. Clinics type their
-- speciality freely ("Dental", "Dentist", "BDS"), so a choice is a list of
-- fragments of which one must appear in the doctor's speciality or
-- qualification. It is not matched against names and addresses.
--
-- Replaces the V16 function, which only this search used. No data is changed.
-- =============================================================================

DROP FUNCTION public_doctor_directory(text[], integer);

-- p_words: lower-case words that must all be found somewhere in the entry.
-- p_speciality: lower-case fragments, any one of them; empty means every speciality.
CREATE FUNCTION public_doctor_directory(p_words text[], p_speciality text[], p_limit integer)
    RETURNS TABLE (doctor_id uuid, doctor_name text, qualification text, speciality text,
                   clinic_name text, address text, city text, state text, booking_token text)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
    SELECT u.id, u.full_name, u.qualification, d.speciality,
           c.name, c.address_line1, c.city, c.state, c.self_registration_token
    FROM booking_settings s
    JOIN clinics c ON c.id = s.clinic_id
    JOIN users u ON u.clinic_id = c.id
    CROSS JOIN LATERAL (SELECT coalesce(nullif(btrim(u.specialization), ''), c.speciality) AS speciality) d
    WHERE s.enabled AND s.listed
      AND c.status = 'ACTIVE' AND c.deleted_at IS NULL AND c.self_registration_token IS NOT NULL
      AND u.role = 'DOCTOR' AND u.active AND u.deleted_at IS NULL
      AND (cardinality(p_speciality) = 0 OR EXISTS (
          SELECT 1 FROM unnest(p_speciality) AS fragment
          WHERE position(fragment IN lower(concat_ws(' ', d.speciality, u.qualification))) > 0))
      AND NOT EXISTS (
          SELECT 1 FROM unnest(p_words) AS word
          WHERE position(word IN lower(concat_ws(' ', u.full_name, u.qualification, u.specialization, c.speciality,
                                                 c.name, c.address_line1, c.city, c.state, c.pincode))) = 0)
    ORDER BY lower(u.full_name), u.id
    LIMIT least(p_limit, 50)
$$;

REVOKE ALL ON FUNCTION public_doctor_directory(text[], text[], integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public_doctor_directory(text[], text[], integer) TO clinicpilot_app;
