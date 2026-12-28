package com.clinicpilot.patient;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.clinicpilot.common.NotFoundException;

/**
 * The two per-clinic values patient registration needs from the
 * {@code clinics} row: the duplicate policy and the patient number counter.
 * Both methods must be called inside a transaction.
 */
@Repository
public class ClinicPatientSettings {

    private final JdbcTemplate jdbc;

    public ClinicPatientSettings(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Reads the duplicate policy and locks the clinic row until the
     * transaction ends. Registrations and edits in one clinic therefore run
     * one at a time, so two identical requests cannot both pass the duplicate
     * check, and patient numbers are handed out without gaps or repeats.
     *
     * <p>{@code NO KEY}: rows that merely refer to the clinic can still be
     * inserted meanwhile. A full lock would hold up a booking at the desk that
     * already has a slot, and deadlock with an online booking for that slot.
     */
    public DuplicatePolicy lockAndGetDuplicatePolicy(UUID clinicId) {
        return jdbc.query(
                        "select patient_duplicate_policy from clinics where id = ? for no key update",
                        (rs, n) -> DuplicatePolicy.valueOf(rs.getString(1)),
                        clinicId)
                .stream()
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Clinic not found"));
    }

    /** Takes the next patient number for the clinic. */
    public int nextPatientNumber(UUID clinicId) {
        Integer number = jdbc.queryForObject(
                "update clinics set next_patient_no = next_patient_no + 1 where id = ? "
                        + "returning next_patient_no - 1",
                Integer.class, clinicId);
        if (number == null) {
            throw new NotFoundException("Clinic not found");
        }
        return number;
    }
}
