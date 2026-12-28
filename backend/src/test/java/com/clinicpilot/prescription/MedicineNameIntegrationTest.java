package com.clinicpilot.prescription;

import static com.clinicpilot.support.TestClockConfig.TODAY;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import com.clinicpilot.support.IntegrationTestBase;

/** The names behind the medicine suggestions. All names are synthetic. */
class MedicineNameIntegrationTest extends IntegrationTestBase {

    private int patients;

    private ResultActions names(String phone) throws Exception {
        return mockMvc.perform(get("/api/v1/medicines")
                .header(HttpHeaders.AUTHORIZATION, bearer(tokenFor(phone))));
    }

    private void catalogue(UUID clinic, String name) {
        ownerJdbc.update("insert into medicine_catalog (clinic_id, name) values (?, ?)", clinic, name);
    }

    /** A visit whose prescription holds the given medicines, signed or still a draft. */
    private void prescribed(UUID clinic, UUID doctor, boolean signed, String... medicines) {
        int n = ++patients;
        UUID patient = ownerJdbc.queryForObject("""
                insert into patients (clinic_id, patient_code, full_name, phone, gender, date_of_birth)
                values (?, ?, 'Synthetic Patient', ?, 'FEMALE', '1990-05-17') returning id
                """, UUID.class, clinic, "T-" + n, "+91000000090" + n);
        UUID visit = ownerJdbc.queryForObject("""
                insert into appointments (clinic_id, patient_id, doctor_id, appointment_date, type, token_number, status, checked_in_at, started_at)
                values (?, ?, ?, ?, 'WALK_IN', ?, 'IN_CONSULTATION', now(), now()) returning id
                """, UUID.class, clinic, patient, doctor, TODAY, n);
        UUID prescription = ownerJdbc.queryForObject("""
                insert into prescriptions (clinic_id, appointment_id, patient_id, doctor_id)
                values (?, ?, ?, ?) returning id
                """, UUID.class, clinic, visit, patient, doctor);
        for (String medicine : medicines) {
            ownerJdbc.update("insert into prescription_items (clinic_id, prescription_id, medicine_name) values (?, ?, ?)",
                    clinic, prescription, medicine);
        }
        if (signed) {
            ownerJdbc.update("update prescriptions set status = 'FINALIZED', finalized_at = now() where id = ?",
                    prescription);
        }
    }

    @Test
    void namesAreTheClinicsOwnMostPrescribedFirstWithoutDrafts() throws Exception {
        catalogue(CLINIC_A, "Catalogue Only");
        catalogue(CLINIC_A, "often used");
        catalogue(CLINIC_B, "Other Clinic Catalogue");
        prescribed(CLINIC_A, DOCTOR_A, true, "Often Used", "Used Once");
        prescribed(CLINIC_A, DOCTOR_A, true, "Often Used");
        prescribed(CLINIC_A, DOCTOR_A, false, "Half Typ");
        prescribed(CLINIC_B, DOCTOR_B, true, "Other Clinic Medicine");

        names(DOCTOR_A_PHONE).andExpect(status().isOk())
                .andExpect(jsonPath("$", contains("Often Used", "Used Once", "Catalogue Only")));
        names(DOCTOR_B_PHONE).andExpect(status().isOk())
                .andExpect(jsonPath("$", contains("Other Clinic Medicine", "Other Clinic Catalogue")));
    }

    @Test
    void onlyDoctorsMayListThem() throws Exception {
        names(RECEPTIONIST_A_PHONE).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/medicines")).andExpect(status().isUnauthorized());
    }
}
