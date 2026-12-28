-- =============================================================================
-- ClinicPilot V7: automatic no-shows
--
-- A booking from an earlier day whose patient never arrived is marked as a
-- no-show by a scheduled job. The job has no signed-in user, so like the
-- other tenant discovery functions in V1 this one runs with the owner's
-- rights and returns only clinic ids; the job then does the work one clinic
-- at a time under normal isolation.
--
-- Adds one function and one index. Changes no table and no data.
-- =============================================================================

CREATE FUNCTION appointment_clinics_with_overdue(p_today date)
    RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp AS
$$
    SELECT DISTINCT a.clinic_id
    FROM appointments a
    WHERE a.status = 'BOOKED' AND a.appointment_date < p_today
$$;

REVOKE ALL ON FUNCTION appointment_clinics_with_overdue(date) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION appointment_clinics_with_overdue(date) TO clinicpilot_app;

-- Keeps the sweep cheap: only bookings still waiting are indexed.
CREATE INDEX appointments_booked_date_idx ON appointments (appointment_date, clinic_id)
    WHERE status = 'BOOKED';
