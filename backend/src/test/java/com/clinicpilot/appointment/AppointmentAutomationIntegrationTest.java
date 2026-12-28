package com.clinicpilot.appointment;

import static com.clinicpilot.support.TestClockConfig.TODAY;
import static com.clinicpilot.support.TestClockConfig.YESTERDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.clinicpilot.support.IntegrationTestBase;

/**
 * The steps nobody has to click any more: starting a prescription starts the
 * consultation, signing it completes the visit, and a booking from an earlier
 * day whose patient never arrived becomes a no-show. All data is synthetic.
 */
class AppointmentAutomationIntegrationTest extends IntegrationTestBase {

    @Autowired
    private AppointmentJobs jobs;

    private String doctorA;
    private String receptionistA;
    private String patient;

    @BeforeEach
    void arrange() throws Exception {
        for (int weekday = 1; weekday <= 7; weekday++) {
            ownerJdbc.update("""
                    insert into doctor_schedules (clinic_id, doctor_id, weekday, start_time, end_time, slot_minutes)
                    values (?, ?, ?, '09:00', '13:00', 15)
                    """, CLINIC_A, DOCTOR_A, weekday);
        }
        ownerJdbc.update("update users set registration_no = 'SYN-MH-0001' where id = ?", DOCTOR_A);
        doctorA = tokenFor(DOCTOR_A_PHONE);
        receptionistA = tokenFor(RECEPTIONIST_A_PHONE);
        patient = id(send(post("/api/v1/patients"), receptionistA,
                Map.of("fullName", "Asha Synthetic", "phone", "0000000111", "gender", "FEMALE"))
                .andExpect(status().isCreated()));
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               String token, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, bearer(token));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
        }
        return mockMvc.perform(request);
    }

    private String id(ResultActions result) throws Exception {
        return json(result.andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private String bookToday(String time) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("patientId", patient);
        body.put("doctorId", DOCTOR_A.toString());
        body.put("type", "SCHEDULED");
        body.put("appointmentDate", TODAY.toString());
        body.put("slotTime", time);
        return id(send(post("/api/v1/appointments"), receptionistA, body).andExpect(status().isCreated()));
    }

    private String checkedInVisit() throws Exception {
        String visit = bookToday("10:15");
        send(post("/api/v1/appointments/" + visit + "/check-in"), receptionistA, null).andExpect(status().isOk());
        return visit;
    }

    private String signedPrescriptionFor(String visit) throws Exception {
        String prescription = id(send(post("/api/v1/prescriptions"), doctorA, Map.of("appointmentId", visit))
                .andExpect(status().isCreated()));
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("version", 0);
        content.put("diagnosis", "Synthetic diagnosis");
        content.put("followUpDate", TODAY.plusDays(7).toString());
        content.put("items", List.of());
        send(put("/api/v1/prescriptions/" + prescription), doctorA, content).andExpect(status().isOk());
        send(post("/api/v1/prescriptions/" + prescription + "/sign"), doctorA, Map.of("version", 1))
                .andExpect(status().isOk());
        return prescription;
    }

    private Map<String, Object> row(String visit) {
        return ownerJdbc.queryForMap(
                "select status, started_at, completed_at, follow_up_date from appointments where id = ?::uuid", visit);
    }

    private List<String> auditActions(String visit) {
        return ownerJdbc.queryForList(
                "select action from audit_logs where entity_id = ?::uuid order by created_at, id", String.class, visit);
    }

    @Test
    void startingAPrescriptionStartsTheConsultation() throws Exception {
        String visit = checkedInVisit();

        send(post("/api/v1/prescriptions"), doctorA, Map.of("appointmentId", visit)).andExpect(status().isCreated());

        assertThat(row(visit)).containsEntry("status", "IN_CONSULTATION");
        assertThat(row(visit).get("started_at")).isNotNull();
        assertThat(auditActions(visit)).containsSubsequence("APPOINTMENT_CHECKED_IN", "APPOINTMENT_STARTED");
        assertThat(ownerJdbc.queryForObject("""
                select new_value ->> 'automatic' from audit_logs
                where entity_id = ?::uuid and action = 'APPOINTMENT_STARTED'
                """, String.class, visit)).isEqualTo("PRESCRIPTION_STARTED");
    }

    @Test
    void signingThePrescriptionCompletesTheVisitWithItsFollowUpDate() throws Exception {
        String visit = checkedInVisit();

        signedPrescriptionFor(visit);

        Map<String, Object> row = row(visit);
        assertThat(row).containsEntry("status", "COMPLETED");
        assertThat(row.get("completed_at")).isNotNull();
        assertThat(row.get("follow_up_date")).hasToString(TODAY.plusDays(7).toString());
        assertThat(auditActions(visit)).containsSubsequence("APPOINTMENT_STARTED", "APPOINTMENT_COMPLETED");
        // The manual button now has nothing left to do.
        send(post("/api/v1/appointments/" + visit + "/complete"), doctorA, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS"));
    }

    @Test
    void theManualStepsStillWorkAndAreNotRepeated() throws Exception {
        String visit = checkedInVisit();
        send(post("/api/v1/appointments/" + visit + "/start"), doctorA, null).andExpect(status().isOk());
        send(post("/api/v1/appointments/" + visit + "/complete"), doctorA, null).andExpect(status().isOk());
        Object completedAt = row(visit).get("completed_at");

        // Written up after the visit was closed by hand: nothing about the visit changes.
        signedPrescriptionFor(visit);

        assertThat(row(visit)).containsEntry("status", "COMPLETED").containsEntry("completed_at", completedAt);
        assertThat(auditActions(visit).stream().filter("APPOINTMENT_COMPLETED"::equals)).hasSize(1);
        assertThat(auditActions(visit).stream().filter("APPOINTMENT_STARTED"::equals)).hasSize(1);
    }

    @Test
    void aBookingFromAnEarlierDayWhosePatientNeverCameBecomesANoShow() throws Exception {
        String missed = bookToday("10:15");
        ownerJdbc.update("update appointments set appointment_date = ? where id = ?::uuid",
                java.sql.Date.valueOf(YESTERDAY), missed);
        String stillToday = bookToday("11:00");
        UUID otherClinicPatient = UUID.randomUUID();
        ownerJdbc.update("""
                insert into patients (id, clinic_id, patient_code, full_name, phone, gender)
                values (?, ?, 'P-000001', 'Other Synthetic', '+910000000211', 'MALE')
                """, otherClinicPatient, CLINIC_B);
        UUID otherClinicVisit = UUID.randomUUID();
        ownerJdbc.update("""
                insert into appointments (id, clinic_id, patient_id, doctor_id, appointment_date, slot_time, type)
                values (?, ?, ?, ?, ?, '10:00', 'SCHEDULED')
                """, otherClinicVisit, CLINIC_B, otherClinicPatient, DOCTOR_B, java.sql.Date.valueOf(YESTERDAY));

        assertThat(jobs.markOverdueNoShows()).isEqualTo(2);

        assertThat(row(missed)).containsEntry("status", "NO_SHOW");
        assertThat(row(otherClinicVisit.toString())).containsEntry("status", "NO_SHOW");
        assertThat(row(stillToday)).containsEntry("status", "BOOKED");
        assertThat(ownerJdbc.queryForMap("""
                select clinic_id, user_id, new_value ->> 'automatic' as automatic from audit_logs
                where entity_id = ?::uuid and action = 'APPOINTMENT_NO_SHOW'
                """, missed))
                .containsEntry("clinic_id", CLINIC_A)
                .containsEntry("user_id", null)
                .containsEntry("automatic", "DAY_ENDED");
        // Nothing left to do on a second pass.
        assertThat(jobs.markOverdueNoShows()).isZero();
    }

    @Test
    void aPatientWhoArrivedIsNeverMarkedAsANoShow() throws Exception {
        String waited = checkedInVisit();
        ownerJdbc.update("update appointments set appointment_date = ? where id = ?::uuid",
                java.sql.Date.valueOf(YESTERDAY), waited);

        assertThat(jobs.markOverdueNoShows()).isZero();

        assertThat(row(waited)).containsEntry("status", "CHECKED_IN");
    }
}
