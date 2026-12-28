package com.clinicpilot;

import static com.clinicpilot.support.TestClockConfig.TODAY;
import static com.clinicpilot.support.TestClockConfig.TOMORROW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.clinicpilot.notification.NotificationJobs;
import com.clinicpilot.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * The five modules working together through the real HTTP API and the real
 * PostgreSQL schema, the way a clinic day goes: the owner sets up the clinic,
 * the front desk registers and books, the patient is seen, prescribed for,
 * billed and reminded, and the numbers land in the report. WhatsApp runs in
 * mock mode. All data is synthetic.
 */
@TestPropertySource(properties = {
        "clinicpilot.whatsapp.provider=mock",
        "clinicpilot.whatsapp.poll-interval=1h"})
class ClinicWorkflowIntegrationTest extends IntegrationTestBase {

    @Autowired
    private NotificationJobs notificationJobs;

    private String owner;         // Dr. Test Alpha, clinic owner
    private String receptionist;
    private String otherClinic;

    @BeforeEach
    void signIn() throws Exception {
        owner = tokenFor(DOCTOR_A_PHONE);
        receptionist = tokenFor(RECEPTIONIST_A_PHONE);
        otherClinic = tokenFor(DOCTOR_B_PHONE);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, bearer(token));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON)
                    .content(body instanceof String text ? text : objectMapper.writeValueAsString(body));
        }
        return mockMvc.perform(request);
    }

    private JsonNode ok(ResultActions result) throws Exception {
        return json(result.andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void aClinicDayFromSetupToReport() throws Exception {
        // -- 1. The owner sets up the clinic: profile, credentials, working hours ---------------
        JsonNode clinic = ok(send(get("/api/v1/clinic"), owner, null));
        assertThat(clinic.get("demoMode").asBoolean()).isFalse();

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("version", clinic.get("version").asLong());
        profile.put("name", "Synthetic Family Clinic");
        profile.put("addressLine1", "12 Placeholder Lane");
        profile.put("city", "Pune");
        profile.put("state", "Maharashtra");
        profile.put("pincode", "411001");
        profile.put("phone", "0000000100");
        profile.put("letterheadTagline", "Synthetic tagline");
        profile.put("prescriptionFooter", "Synthetic footer");
        profile.put("patientDuplicatePolicy", "NAME_AND_PHONE");
        send(put("/api/v1/clinic"), owner, profile)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Synthetic Family Clinic"))
                .andExpect(jsonPath("$.phone").value("+910000000100"));
        // The front desk can read the profile but not change it.
        send(get("/api/v1/clinic"), receptionist, null).andExpect(jsonPath("$.name").value("Synthetic Family Clinic"));
        send(put("/api/v1/clinic"), receptionist, profile).andExpect(status().isForbidden());

        send(put("/api/v1/doctors/" + DOCTOR_A + "/credentials"), owner,
                Map.of("qualification", "MBBS, MD", "specialization", "General Physician", "registrationNo", "SYN-MH-0001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationNo").value("SYN-MH-0001"));

        List<Map<String, Object>> sessions = new java.util.ArrayList<>();
        for (int weekday = 1; weekday <= 7; weekday++) {
            sessions.add(Map.of("weekday", weekday, "startTime", "09:00", "endTime", "13:00", "slotMinutes", 15));
        }
        send(put("/api/v1/doctors/" + DOCTOR_A + "/schedule"), owner, Map.of("sessions", sessions))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(7)));

        // -- 2. The front desk registers a patient and books two visits ------------------------
        String patient = ok(send(post("/api/v1/patients"), receptionist, Map.of(
                "fullName", "Asha Synthetic", "phone", "0000000111", "gender", "FEMALE",
                "dateOfBirth", "1990-05-17", "whatsappOptIn", true))).get("id").asText();
        send(get("/api/v1/patients").param("q", "asha"), receptionist, null)
                .andExpect(jsonPath("$.items[0].patientCode").value("P-000001"));

        send(get("/api/v1/doctors/" + DOCTOR_A + "/slots").param("date", TODAY.toString()), receptionist, null)
                .andExpect(jsonPath("$.working").value(true));
        String visit = ok(send(post("/api/v1/appointments"), receptionist, Map.of(
                "patientId", patient, "doctorId", DOCTOR_A.toString(), "type", "SCHEDULED",
                "appointmentDate", TODAY.toString(), "slotTime", "10:15", "reason", "Synthetic reason"))).get("id").asText();
        String tomorrow = ok(send(post("/api/v1/appointments"), receptionist, Map.of(
                "patientId", patient, "doctorId", DOCTOR_A.toString(), "type", "SCHEDULED",
                "appointmentDate", TOMORROW.toString(), "slotTime", "11:00"))).get("id").asText();

        // Booking queued WhatsApp messages; the job "sends" the ones that are due, once.
        assertThat(notificationJobs.runOnce().sent()).isEqualTo(2);      // both confirmations
        assertThat(notificationJobs.runOnce().total()).isZero();
        send(get("/api/v1/notifications"), receptionist, null).andExpect(jsonPath("$.totalItems").value(3));

        // -- 3. The patient arrives and is seen -----------------------------------------------
        send(post("/api/v1/appointments/" + visit + "/check-in"), receptionist, null)
                .andExpect(jsonPath("$.tokenNumber").value(1));
        send(get("/api/v1/appointments").param("status", "CHECKED_IN"), owner, null)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].patient.fullName").value("Asha Synthetic"));
        send(post("/api/v1/appointments/" + visit + "/start"), owner, null)
                .andExpect(jsonPath("$.status").value("IN_CONSULTATION"));

        // -- 4. The doctor writes and signs the prescription ----------------------------------
        send(post("/api/v1/prescriptions"), receptionist, Map.of("appointmentId", visit)).andExpect(status().isForbidden());
        String prescription = ok(send(post("/api/v1/prescriptions"), owner, Map.of("appointmentId", visit)))
                .get("id").asText();
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("version", 0);
        content.put("diagnosis", "Synthetic diagnosis");
        content.put("advice", "Synthetic advice");
        content.put("followUpDate", TODAY.plusDays(7).toString());
        content.put("items", List.of(Map.of("medicineName", "Synthetic Medicine 1", "dosage", "500 mg",
                "frequency", "1-0-1", "duration", "5 days")));
        send(put("/api/v1/prescriptions/" + prescription), owner, content).andExpect(status().isOk());
        send(post("/api/v1/prescriptions/" + prescription + "/sign"), owner, "{\"version\":1}")
                .andExpect(jsonPath("$.status").value("FINALIZED"));
        send(get("/api/v1/prescriptions/" + prescription + "/pdf"), receptionist, null)
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));

        // -- 5. Billing and payment ---------------------------------------------------------------
        send(put("/api/v1/appointments/" + visit + "/bill"), receptionist, "{\"amount\":600}").andExpect(status().isOk());
        send(post("/api/v1/appointments/" + visit + "/payments"), receptionist, "{\"amount\":400,\"mode\":\"UPI\"}")
                .andExpect(jsonPath("$.pendingAmount").value(200.00));
        // Signing the prescription completed the visit; nobody pressed "Complete".
        send(get("/api/v1/appointments/" + visit), owner, null)
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // -- 6. Everything shows up where it should -------------------------------------------
        send(get("/api/v1/reports/summary"), owner, null)
                .andExpect(jsonPath("$.appointments.total").value(1))
                .andExpect(jsonPath("$.appointments.completed").value(1))
                .andExpect(jsonPath("$.newPatients").value(1))
                .andExpect(jsonPath("$.revenue.billed").value(600.00))
                .andExpect(jsonPath("$.revenue.collected").value(400.00))
                .andExpect(jsonPath("$.revenue.pending").value(200.00));
        send(get("/api/v1/reports/summary"), receptionist, null)
                .andExpect(jsonPath("$.appointments.total").value(1))
                .andExpect(jsonPath("$.revenueVisible").value(false));
        send(get("/api/v1/prescriptions").param("patientId", patient), receptionist, null)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].diagnosis").value("Synthetic diagnosis"));
        // Confirmations (2), tomorrow's reminder... and the follow-up reminder queued by signing.
        send(get("/api/v1/notifications").param("type", "FOLLOW_UP"), receptionist, null)
                .andExpect(jsonPath("$.totalItems").value(1));

        // Cancelling tomorrow's visit cancels its unsent reminder.
        send(post("/api/v1/appointments/" + tomorrow + "/cancel"), receptionist, "{\"reason\":\"Synthetic\"}")
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        send(get("/api/v1/notifications").param("status", "CANCELLED"), receptionist, null)
                .andExpect(jsonPath("$.totalItems").value(1));

        // -- 7. None of it is visible to another clinic ---------------------------------------
        send(get("/api/v1/patients"), otherClinic, null).andExpect(jsonPath("$.totalItems").value(0));
        send(get("/api/v1/appointments"), otherClinic, null).andExpect(jsonPath("$", hasSize(0)));
        send(get("/api/v1/notifications"), otherClinic, null).andExpect(jsonPath("$.totalItems").value(0));
        send(get("/api/v1/prescriptions/" + prescription), otherClinic, null).andExpect(status().isNotFound());
        send(get("/api/v1/reports/summary"), otherClinic, null).andExpect(jsonPath("$.revenue.collected").value(0.00));
        send(get("/api/v1/clinic"), otherClinic, null).andExpect(jsonPath("$.name").value("Synthetic Clinic B"));

        // Every step above left an audit entry for clinic A, and none for clinic B.
        assertThat(ownerJdbc.queryForList("select distinct action from audit_logs where clinic_id = ?", String.class,
                CLINIC_A)).contains("CLINIC_UPDATED", "DOCTOR_CREDENTIALS_UPDATED", "DOCTOR_SCHEDULE_REPLACED",
                "PATIENT_CREATED", "APPOINTMENT_BOOKED", "APPOINTMENT_CHECKED_IN", "PRESCRIPTION_SIGNED",
                "VISIT_BILLED", "PAYMENT_RECORDED", "APPOINTMENT_COMPLETED", "APPOINTMENT_CANCELLED");
        assertThat(ownerJdbc.queryForObject("select count(*) from audit_logs where clinic_id = ?", Long.class,
                CLINIC_B)).isZero();
    }

    @Test
    void clinicProfileRulesAndDoctorCredentials() throws Exception {
        long version = ok(send(get("/api/v1/clinic"), owner, null)).get("version").asLong();
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("version", version);
        profile.put("name", " ");
        profile.put("addressLine1", "12 Placeholder Lane");
        profile.put("city", "Pune");
        profile.put("state", "Maharashtra");
        profile.put("pincode", "4110");
        profile.put("phone", "0000000100");
        profile.put("email", "not-an-email");
        profile.put("patientDuplicatePolicy", "PHONE");

        send(put("/api/v1/clinic"), owner, profile).andExpect(status().isBadRequest());

        profile.put("name", "Synthetic Family Clinic");
        profile.put("pincode", "411001");
        profile.put("email", "desk@synthetic.example");
        send(put("/api/v1/clinic"), owner, profile)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.patientDuplicatePolicy").value("PHONE"));
        // The same version again is stale.
        send(put("/api/v1/clinic"), owner, profile)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE"));

        // A non-owner doctor may set their own credentials, not a colleague's or the clinic's.
        String colleague = tokenFor(DOCTOR_A2_PHONE);
        send(put("/api/v1/doctors/" + DOCTOR_A2 + "/credentials"), colleague, Map.of("registrationNo", "SYN-MH-0002"))
                .andExpect(status().isOk());
        send(put("/api/v1/doctors/" + DOCTOR_A + "/credentials"), colleague, Map.of("registrationNo", "SYN-X"))
                .andExpect(status().isForbidden());
        send(put("/api/v1/clinic"), colleague, profile).andExpect(status().isForbidden());
        send(put("/api/v1/doctors/" + DOCTOR_A + "/credentials"), otherClinic, Map.of("registrationNo", "SYN-X"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/clinic")).andExpect(status().isUnauthorized());
    }
}
