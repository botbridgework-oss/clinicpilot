-- =============================================================================
-- ClinicPilot V18: a public page for each doctor, /dr/{slug}
--
--   * doctor_pages              the short name in the address, made from the
--     doctor's name when the doctor is added ("asha-rao", then "asha-rao-2").
--     It never changes afterwards, so a printed QR code keeps working.
--   * public_doctor_page        what the page shows. Like the directory, it
--     answers only for clinics whose owner chose to be listed.
--   * public_doctor_directory   as in V17, and now returns the slug.
--
-- Existing doctors get a row in the new table. No existing row is changed.
-- =============================================================================

CREATE TABLE doctor_pages (
    doctor_id  uuid PRIMARY KEY,
    clinic_id  uuid        NOT NULL REFERENCES clinics (id),
    slug       text        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT doctor_pages_doctor_fk FOREIGN KEY (clinic_id, doctor_id) REFERENCES users (clinic_id, id),
    CONSTRAINT doctor_pages_slug_key    UNIQUE (slug),
    CONSTRAINT doctor_pages_slug_format CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$')
);
CREATE INDEX doctor_pages_clinic_idx ON doctor_pages (clinic_id);

GRANT SELECT ON doctor_pages TO clinicpilot_app;
ALTER TABLE doctor_pages ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON doctor_pages
    USING (clinic_id = current_clinic_id())
    WITH CHECK (clinic_id = current_clinic_id());

-- Owner's rights: a slug must be free across every clinic, not only this one.
CREATE FUNCTION create_doctor_page() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
DECLARE
    base   text := btrim(left(btrim(regexp_replace(lower(regexp_replace(NEW.full_name, '^\s*dr\.?\s+', '', 'i')),
                                                   '[^a-z0-9]+', '-', 'g'), '-'), 60), '-');
    suffix integer := 1;
BEGIN
    IF base = '' THEN
        base := 'doctor';   -- a name with no Latin letters
    END IF;
    WHILE NOT EXISTS (SELECT 1 FROM doctor_pages WHERE doctor_id = NEW.id) LOOP
        INSERT INTO doctor_pages (doctor_id, clinic_id, slug)
        VALUES (NEW.id, NEW.clinic_id, base || CASE WHEN suffix = 1 THEN '' ELSE '-' || suffix END)
        ON CONFLICT DO NOTHING;
        suffix := suffix + 1;
    END LOOP;
    RETURN NULL;
END
$$;
REVOKE ALL ON FUNCTION create_doctor_page() FROM PUBLIC;

CREATE TRIGGER users_create_doctor_page AFTER INSERT ON users
    FOR EACH ROW WHEN (NEW.role = 'DOCTOR') EXECUTE FUNCTION create_doctor_page();

-- Doctors added before this migration, oldest first, named by the same rules.
WITH named AS (
    SELECT id, clinic_id, created_at,
           coalesce(nullif(btrim(left(btrim(regexp_replace(lower(regexp_replace(full_name, '^\s*dr\.?\s+', '', 'i')),
                                                           '[^a-z0-9]+', '-', 'g'), '-'), 60), '-'), ''), 'doctor') AS base
    FROM users WHERE role = 'DOCTOR'
), numbered AS (
    SELECT *, row_number() OVER (PARTITION BY base ORDER BY created_at, id) AS n FROM named
)
INSERT INTO doctor_pages (doctor_id, clinic_id, slug)
SELECT id, clinic_id,
       -- A repeated name takes part of the id: "-2" could be someone's own name.
       CASE WHEN n = 1 THEN base ELSE base || '-' || left(replace(id::text, '-', ''), 12) END
FROM numbered;

CREATE FUNCTION public_doctor_page(p_slug text)
    RETURNS TABLE (clinic_id uuid, doctor_id uuid, doctor_name text, qualification text, speciality text,
                   clinic_name text, clinic_phone text, address text, city text, state text, pincode text,
                   booking_token text)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
    SELECT c.id, u.id, u.full_name, u.qualification, coalesce(nullif(btrim(u.specialization), ''), c.speciality),
           c.name, c.phone, c.address_line1, c.city, c.state, c.pincode, c.self_registration_token
    FROM doctor_pages p
    JOIN users u ON u.id = p.doctor_id
    JOIN clinics c ON c.id = p.clinic_id
    JOIN booking_settings s ON s.clinic_id = c.id
    WHERE p.slug = p_slug
      AND s.enabled AND s.listed
      AND c.status = 'ACTIVE' AND c.deleted_at IS NULL AND c.self_registration_token IS NOT NULL
      AND u.role = 'DOCTOR' AND u.active AND u.deleted_at IS NULL
$$;
REVOKE ALL ON FUNCTION public_doctor_page(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public_doctor_page(text) TO clinicpilot_app;

DROP FUNCTION public_doctor_directory(text[], text[], integer);

-- p_words: lower-case words that must all be found somewhere in the entry.
-- p_speciality: lower-case fragments, any one of them; empty means every speciality.
CREATE FUNCTION public_doctor_directory(p_words text[], p_speciality text[], p_limit integer)
    RETURNS TABLE (doctor_id uuid, doctor_name text, qualification text, speciality text,
                   clinic_name text, address text, city text, state text, booking_token text, slug text)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
    SELECT u.id, u.full_name, u.qualification, d.speciality,
           c.name, c.address_line1, c.city, c.state, c.self_registration_token, p.slug
    FROM booking_settings s
    JOIN clinics c ON c.id = s.clinic_id
    JOIN users u ON u.clinic_id = c.id
    JOIN doctor_pages p ON p.doctor_id = u.id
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
