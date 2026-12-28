package com.clinicpilot.recall;

import static com.clinicpilot.support.TestClockConfig.TODAY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import com.clinicpilot.support.IntegrationTestBase;

/**
 * The patient recall figures on the reports dashboard, against the real
 * PostgreSQL schema. The clock is frozen at 10:00 on {@code TODAY}.
 */
@TestPropertySource(properties = {
        "clinicpilot.whatsapp.provider=mock",
        "clinicpilot.whatsapp.poll-interval=1h",
        "clinicpilot.appointments.no-show-sweep-initial-delay=1h",
        "clinicpilot.recalls.status-refresh-initial-delay=1h",
        "clinicpilot.recalls.status-refresh-interval=1h"})
class RecallReportIntegrationTest extends IntegrationTestBase {

    private static final String APPOINTMENTS = "/api/v1/appointments";

    private String doctorA;
    private String receptionistA;
    private String doctorB;

    /** Has agreed to WhatsApp messages. */
    private String asha;
    /** Has not. */
    private String ravi;

    @BeforeEach
    void arrange() throws Exception {
        for (int weekday = 1; weekday <= 7; weekday++) {
            insertSession(CLINIC_A, DOCTOR_A, weekday);
            insertSession(CLINIC_B, DOCTOR_B, weekday);
        }
        doctorA = tokenFor(DOCTOR_A_PHONE);
        receptionistA = tokenFor(RECEPTIONIST_A_PHONE);
        doctorB = tokenFor(DOCTOR_B_PHONE);
        asha = registerPatient(receptionistA, "Asha Synthetic", "0000000111", true);
        ravi = registerPatient(receptionistA, "Ravi Synthetic", "0000000112", false);
    }

    // -- helpers -------------------------------------------------------------

    private void insertSession(UUID clinicId, UUID doctorId, int weekday) {
        ownerJdbc.update("""
                insert into doctor_schedules (clinic_id, doctor_id, weekday, start_time, end_time, slot_minutes)
                values (?, ?, ?, '09:00', '13:00', 15)
                """, clinicId, doctorId, weekday);
    }

    private String registerPatient(String token, String name, String phone, boolean optIn) throws Exception {
        return json(mockMvc.perform(post("/api/v1/patients")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", name, "phone", phone, "gender", "OTHER", "whatsappOptIn", optIn))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private String book(String token, String patientId, UUID doctorId, LocalDate date, String time)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("patientId", patientId);
        body.put("doctorId", doctorId.toString());
        body.put("type", "SCHEDULED");
        body.put("appointmentDate", date.toString());
        body.put("slotTime", time);
        return json(mockMvc.perform(post(APPOINTMENTS)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private void act(String token, String appointmentId, String action, String jsonBody) throws Exception {
        var request = post(APPOINTMENTS + "/" + appointmentId + "/" + action)
                .header(HttpHeaders.AUTHORIZATION, bearer(token));
        if (jsonBody != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(jsonBody);
        }
        mockMvc.perform(request).andExpect(status().isOk());
    }

    /** A visit today, completed with a follow-up. Returns the visit's id. */
    private String visitWithFollowUp(String token, String patientId, UUID doctorId, String time, LocalDate followUp,
                                     String instructions, int reminderDays) throws Exception {
        String visit = book(token, patientId, doctorId, TODAY, time);
        act(token, visit, "check-in", null);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("followUpDate", followUp.toString());
        body.put("followUpInstructions", instructions);
        body.put("reminderDaysBefore", reminderDays);
        act(token, visit, "complete", objectMapper.writeValueAsString(body));
        return visit;
    }

    private ResultActions report(String token, String... params) throws Exception {
        var request = get("/api/v1/reports/summary").header(HttpHeaders.AUTHORIZATION, bearer(token));
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(request).andExpect(status().isOk());
    }

    private static void expect(ResultActions report, int due, int reminded, int booked, int completed, int closed,
                               Integer percent) throws Exception {
        report.andExpect(jsonPath("$.recalls.due").value(due))
                .andExpect(jsonPath("$.recalls.reminded").value(reminded))
                .andExpect(jsonPath("$.recalls.booked").value(booked))
                .andExpect(jsonPath("$.recalls.completed").value(completed))
                .andExpect(jsonPath("$.recalls.closedWithoutVisit").value(closed))
                .andExpect(jsonPath("$.recalls.conversionPercent").value(percent));
    }

    private int earlierVisits;

    /** A visit some ten days ago, each on a day of its own, whose follow-up is due on the given date. */
    private String earlierVisit(String patient, String time, LocalDate followUp) throws Exception {
        String visit = visitWithFollowUp(doctorA, patient, DOCTOR_A, time, TODAY.plusDays(7), null, 1);
        ownerJdbc.update("""
                update appointments set follow_up_date = null, appointment_date = ? where id = ?::uuid
                """, TODAY.minusDays(10 + earlierVisits++), visit);
        ownerJdbc.update("update patient_recalls set follow_up_date = ? where appointment_id = ?::uuid",
                followUp, visit);
        return visit;
    }

    private void reminder(String visit, String status) {
        ownerJdbc.update("""
                update notifications set status = ?, sent_at = now(), wa_message_id = 'test-' || id
                where appointment_id = ?::uuid and type = 'FOLLOW_UP'
                """, status, visit);
    }

    @Test
    void countsFollowUpsDueInThePeriodAndWhatBecameOfThem() throws Exception {
        String meena = registerPatient(receptionistA, "Meena Synthetic", "0000000113", true);
        String came = earlierVisit(asha, "10:15", TODAY.minusDays(1));
        earlierVisit(ravi, "10:30", TODAY);
        String closed = earlierVisit(meena, "10:45", TODAY);
        reminder(came, "READ");

        String back = book(receptionistA, asha, DOCTOR_A, TODAY, "11:00");
        act(receptionistA, back, "check-in", null);
        act(doctorA, back, "complete", "{}");
        book(receptionistA, ravi, DOCTOR_A, TODAY.plusDays(1), "11:00");
        String recall = ownerJdbc.queryForObject(
                "select id::text from patient_recalls where appointment_id = ?::uuid", String.class, closed);
        mockMvc.perform(post("/api/v1/recalls/" + recall + "/complete")
                .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());

        // The receptionist sees them too: they are counts, not money.
        expect(report(receptionistA, "from", TODAY.minusDays(1).toString(), "to", TODAY.toString()), 3, 1, 2, 1, 1, 33);
        // Only the follow-up date decides the period.
        expect(report(doctorA), 2, 0, 1, 0, 1, 0);
        expect(report(doctorA, "from", TODAY.minusDays(1).toString(), "to", TODAY.minusDays(1).toString()),
                1, 1, 1, 1, 0, 100);
    }

    @Test
    void aCancelledAppointmentIsNotABookingAndAMissedOneIsNotAReturn() throws Exception {
        earlierVisit(asha, "10:15", TODAY);
        String booking = book(receptionistA, asha, DOCTOR_A, TODAY, "11:00");
        act(receptionistA, booking, "cancel", "{}");
        expect(report(doctorA), 1, 0, 0, 0, 0, 0);

        act(receptionistA, book(receptionistA, asha, DOCTOR_A, TODAY, "11:15"), "no-show", null);
        expect(report(doctorA), 1, 0, 1, 0, 0, 0);
    }

    @Test
    void onlyRemindersThatWentOutAreCounted() throws Exception {
        String visit = earlierVisit(asha, "10:15", TODAY);
        for (String status : List.of("SENT", "DELIVERED", "READ")) {
            reminder(visit, status);
            report(doctorA).andExpect(jsonPath("$.recalls.reminded").value(1));
        }
        for (String status : List.of("PENDING", "CANCELLED", "FAILED")) {
            reminder(visit, status);
            report(doctorA).andExpect(jsonPath("$.recalls.reminded").value(0));
        }
    }

    @Test
    void narrowsToTheDoctorWhoAskedAndNeverShowsAnotherClinic() throws Exception {
        earlierVisit(asha, "10:15", TODAY);

        expect(report(doctorA, "doctorId", DOCTOR_A.toString()), 1, 0, 0, 0, 0, 0);
        expect(report(doctorA, "doctorId", DOCTOR_A2.toString()), 0, 0, 0, 0, 0, null);
        expect(report(doctorB), 0, 0, 0, 0, 0, null);
    }
}
