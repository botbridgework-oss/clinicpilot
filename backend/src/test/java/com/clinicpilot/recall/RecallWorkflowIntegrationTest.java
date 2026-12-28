package com.clinicpilot.recall;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static com.clinicpilot.support.TestClockConfig.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import com.clinicpilot.appointment.AppointmentJobs;
import com.clinicpilot.support.IntegrationTestBase;

/**
 * The receptionist workflow against the real PostgreSQL schema: recording
 * contacts, snoozing, marking completed and reopening a recall, who may do
 * it, and how appointment events move a recall at once, without waiting for
 * the background job. Both jobs are off; the WhatsApp provider is the mock.
 * The clock is frozen at 10:00 on {@code TODAY}.
 */
@TestPropertySource(properties = {
        "clinicpilot.whatsapp.provider=mock",
        "clinicpilot.whatsapp.poll-interval=1h",
        "clinicpilot.appointments.no-show-sweep-initial-delay=1h",
        "clinicpilot.recalls.status-refresh-initial-delay=1h",
        "clinicpilot.recalls.status-refresh-interval=1h"})
class RecallWorkflowIntegrationTest extends IntegrationTestBase {

    private static final String APPOINTMENTS = "/api/v1/appointments";
    private static final LocalDate IN_A_WEEK = TODAY.plusDays(7);

    @Autowired
    private RecallJobs recallJobs;

    @Autowired
    private AppointmentJobs appointmentJobs;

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

    /** The visit's follow-up messages, oldest first. */
    private List<Map<String, Object>> remindersOf(String appointmentId) {
        return ownerJdbc.queryForList("""
                select id, status, scheduled_at, template_name, template_params::text as params, recipient_phone,
                       wa_message_id, provider_response, error_message, clinic_id
                from notifications
                where appointment_id = ?::uuid and type = 'FOLLOW_UP'
                order by created_at, id
                """, appointmentId);
    }

    private String recallOf(String visit) {
        return ownerJdbc.queryForObject("select id::text from patient_recalls where appointment_id = ?::uuid",
                String.class, visit);
    }

    private String statusOf(String visit) {
        return ownerJdbc.queryForObject("select status from patient_recalls where appointment_id = ?::uuid",
                String.class, visit);
    }

    private ResultActions onRecall(String token, String recallId, String action, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/recalls/" + recallId + "/" + action)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions dashboard(String token, String... params) throws Exception {
        var request = get("/api/v1/recalls").header(HttpHeaders.AUTHORIZATION, bearer(token));
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(request).andExpect(status().isOk());
    }

    private static String until(LocalDate date) {
        return "{\"until\":\"" + date + "\"}";
    }

    private String ashasRecallVisit() throws Exception {
        return visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:15", IN_A_WEEK, null, 1);
    }

    /** Moves the follow-up into the past, as if the date had gone by. */
    private void makeOverdue(String visit) {
        ownerJdbc.update("update patient_recalls set follow_up_date = ?, status = 'OVERDUE' where appointment_id = ?::uuid",
                TODAY.minusDays(3), visit);
    }

    private int audited(String action) {
        return ownerJdbc.queryForObject("select count(*) from audit_logs where action = ?", Integer.class, action);
    }

    // -- record contact ------------------------------------------------------

    @Test
    void aReceptionistRecordsContactsAndTheyAreListedNewestFirst() throws Exception {
        String visit = ashasRecallVisit();
        String recall = recallOf(visit);

        onRecall(receptionistA, recall, "contacts", "{\"channel\":\"PHONE\",\"outcome\":\"NO_ANSWER\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("UPCOMING"));
        onRecall(doctorA, recall, "contacts",
                "{\"channel\":\"WHATSAPP\",\"outcome\":\"WILL_COME\",\"note\":\"  Prefers mornings  \"}")
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/recalls/" + recall + "/contacts")
                        .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].outcome", contains("WILL_COME", "NO_ANSWER")))
                .andExpect(jsonPath("$[0].note").value("Prefers mornings"))
                .andExpect(jsonPath("$[0].contactedBy").value("Dr. Test Alpha"))
                .andExpect(jsonPath("$[0].contactedAt").exists());
        dashboard(receptionistA, "q", "Asha")
                .andExpect(jsonPath("$.items[0].contactCount").value(2))
                .andExpect(jsonPath("$.items[0].lastContactOutcome").value("WILL_COME"));
        assertThat(audited("RECALL_CONTACTED")).isEqualTo(2);
    }

    @Test
    void aContactNeedsAChannelAndAnOutcomeAndAShortNote() throws Exception {
        String recall = recallOf(ashasRecallVisit());

        onRecall(receptionistA, recall, "contacts", "{\"channel\":\"PHONE\"}").andExpect(status().isBadRequest());
        onRecall(receptionistA, recall, "contacts", "{\"outcome\":\"DECLINED\"}").andExpect(status().isBadRequest());
        onRecall(receptionistA, recall, "contacts", "{\"channel\":\"PIGEON\",\"outcome\":\"DECLINED\"}")
                .andExpect(status().isBadRequest());
        onRecall(receptionistA, recall, "contacts", "{\"channel\":\"PHONE\",\"outcome\":\"DECLINED\",\"note\":\""
                + "x".repeat(501) + "\"}").andExpect(status().isBadRequest());

        assertThat(ownerJdbc.queryForObject("select count(*) from patient_recall_contacts", Integer.class)).isZero();
    }

    @Test
    void contactHistoryStaysWithThePatientWhenTheFollowUpIsWithdrawn() throws Exception {
        String visit = ashasRecallVisit();
        onRecall(receptionistA, recallOf(visit), "contacts", "{\"channel\":\"PHONE\",\"outcome\":\"DECLINED\"}")
                .andExpect(status().isCreated());

        mockMvc.perform(put(APPOINTMENTS + "/" + visit + "/follow-up")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"required\":false}"))
                .andExpect(status().isOk());

        assertThat(ownerJdbc.queryForObject("""
                select count(*) from patient_recall_contacts where patient_id = ?::uuid and recall_id is null
                """, Integer.class, asha)).isEqualTo(1);
    }

    // -- snooze --------------------------------------------------------------

    @Test
    void snoozingPutsAnOverdueRecallAsideUntilTheDateThenItComesBack() throws Exception {
        String visit = ashasRecallVisit();
        makeOverdue(visit);

        onRecall(receptionistA, recallOf(visit), "snooze", until(TODAY.plusDays(3)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SNOOZED"))
                .andExpect(jsonPath("$.snoozedUntil").value(TODAY.plusDays(3).toString()));
        dashboard(receptionistA, "category", "SNOOZED")
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].daysOverdue").value(0))
                .andExpect(jsonPath("$.summary.overdue").value(0));

        // The date arrives.
        ownerJdbc.update("update patient_recalls set snoozed_until = ?", TODAY);
        recallJobs.refreshStatuses();
        assertThat(statusOf(visit)).isEqualTo("OVERDUE");
    }

    @Test
    void theSnoozeDateMustBeAfterTodayAndWithinTheLimit() throws Exception {
        String recall = recallOf(ashasRecallVisit());

        onRecall(receptionistA, recall, "snooze", until(TODAY)).andExpect(status().isBadRequest());
        onRecall(receptionistA, recall, "snooze", until(TODAY.plusDays(181))).andExpect(status().isBadRequest());
        onRecall(receptionistA, recall, "snooze", "{}").andExpect(status().isBadRequest());
        onRecall(receptionistA, recall, "snooze", until(TODAY.plusDays(180))).andExpect(status().isOk());
    }

    @Test
    void aSnoozedPatientIsNotRemindedUntilTheRecallIsReopened() throws Exception {
        String visit = ashasRecallVisit();
        assertThat(remindersOf(visit)).extracting(row -> row.get("status")).containsExactly("PENDING");

        onRecall(receptionistA, recallOf(visit), "snooze", until(TODAY.plusDays(2))).andExpect(status().isOk());
        assertThat(remindersOf(visit)).extracting(row -> row.get("status")).containsExactly("CANCELLED");
        assertThat(recallJobs.syncReminders().queued()).isZero();

        onRecall(receptionistA, recallOf(visit), "reopen", "{}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UPCOMING"));
        assertThat(remindersOf(visit)).extracting(row -> row.get("status"))
                .containsExactlyInAnyOrder("CANCELLED", "PENDING");
    }

    // -- mark completed ------------------------------------------------------

    @Test
    void markingCompletedClosesTheRecallAndWithdrawsItsReminder() throws Exception {
        String visit = ashasRecallVisit();
        String recall = recallOf(visit);

        onRecall(receptionistA, recall, "complete", "{\"note\":\"Seen at another hospital\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.closedAt").exists());

        assertThat(remindersOf(visit)).extracting(row -> row.get("status")).containsExactly("CANCELLED");
        recallJobs.refreshStatuses();
        assertThat(statusOf(visit)).isEqualTo("COMPLETED");
        dashboard(receptionistA, "q", "Asha").andExpect(jsonPath("$.items[0].closedByStaff").value(true));
        // Once is enough, and a completed recall cannot be snoozed.
        onRecall(receptionistA, recall, "complete", "{}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(RecallWorkflowService.RECALL_CLOSED));
        onRecall(receptionistA, recall, "snooze", until(IN_A_WEEK)).andExpect(status().isConflict());
        assertThat(audited("RECALL_COMPLETED")).isEqualTo(1);
    }

    @Test
    void aMistakenCompletionCanBeReopenedButThereMustBeSomethingToReopen() throws Exception {
        String visit = ashasRecallVisit();
        makeOverdue(visit);
        String recall = recallOf(visit);
        onRecall(receptionistA, recall, "reopen", "{}").andExpect(status().isConflict());
        onRecall(receptionistA, recall, "complete", "{}").andExpect(status().isOk());

        onRecall(receptionistA, recall, "reopen", "{}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OVERDUE"));
    }

    @Test
    void aNewFollowUpDateFromTheDoctorStartsACompletedRecallAfresh() throws Exception {
        String visit = ashasRecallVisit();
        onRecall(receptionistA, recallOf(visit), "complete", "{}").andExpect(status().isOk());

        mockMvc.perform(put(APPOINTMENTS + "/" + visit + "/follow-up")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"required\":true,\"followUpDate\":\"" + TODAY.plusDays(20) + "\"}"))
                .andExpect(status().isOk());

        assertThat(statusOf(visit)).isEqualTo("UPCOMING");
    }

    // -- appointment events --------------------------------------------------

    @Test
    void bookingAndCancellingMoveTheRecallAndItsReminderAtOnce() throws Exception {
        String visit = ashasRecallVisit();

        String booking = book(receptionistA, asha, DOCTOR_A, TODAY.plusDays(3), "10:30");
        assertThat(statusOf(visit)).isEqualTo("BOOKED");
        assertThat(remindersOf(visit)).extracting(row -> row.get("status")).containsExactly("CANCELLED");
        onRecall(receptionistA, recallOf(visit), "snooze", until(IN_A_WEEK)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(RecallWorkflowService.RECALL_BOOKED));

        act(receptionistA, booking, "cancel", "{}");
        assertThat(statusOf(visit)).isEqualTo("UPCOMING");
        assertThat(remindersOf(visit)).extracting(row -> row.get("status"))
                .containsExactlyInAnyOrder("CANCELLED", "PENDING");
    }

    /** A visit of Asha's from ten days ago whose follow-up date has passed. */
    private String earlierOverdueVisit() throws Exception {
        String visit = ashasRecallVisit();
        ownerJdbc.update("update appointments set follow_up_date = null, appointment_date = ? where id = ?::uuid",
                TODAY.minusDays(10), visit);
        makeOverdue(visit);
        return visit;
    }

    @Test
    void aCompletedReturnVisitCompletesTheRecallAndItsOwnFollowUpIsNew() throws Exception {
        String earlier = earlierOverdueVisit();

        String back = visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:30", TODAY.plusDays(14), null, 1);

        assertThat(statusOf(earlier)).isEqualTo("COMPLETED");
        assertThat(statusOf(back)).isEqualTo("UPCOMING");
        assertThat(remindersOf(back)).extracting(row -> row.get("status")).containsExactly("PENDING");
    }

    @Test
    void signingThePrescriptionOfAReturnVisitCompletesTheRecall() throws Exception {
        String earlier = earlierOverdueVisit();
        ownerJdbc.update("update users set registration_no = 'SYN-MH-0001' where id = ?", DOCTOR_A);
        String back = book(receptionistA, asha, DOCTOR_A, TODAY, "10:30");
        act(receptionistA, back, "check-in", null);
        assertThat(statusOf(earlier)).isEqualTo("BOOKED");

        String prescription = json(mockMvc.perform(post("/api/v1/prescriptions")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"appointmentId\":\"" + back + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        long version = json(mockMvc.perform(put("/api/v1/prescriptions/" + prescription)
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":0,\"diagnosis\":\"Synthetic\",\"items\":[]}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("version").asLong();
        mockMvc.perform(post("/api/v1/prescriptions/" + prescription + "/sign")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + version + "}"))
                .andExpect(status().isOk());

        assertThat(statusOf(earlier)).isEqualTo("COMPLETED");
    }

    @Test
    void aMissedAppointmentMakesTheRecallOverdueAgain() throws Exception {
        String visit = earlierOverdueVisit();
        String booking = book(receptionistA, asha, DOCTOR_A, TODAY, "10:30");
        assertThat(statusOf(visit)).isEqualTo("BOOKED");
        act(receptionistA, booking, "no-show", null);
        assertThat(statusOf(visit)).isEqualTo("OVERDUE");

        // The same when the nightly sweep finds it.
        String missed = book(receptionistA, asha, DOCTOR_A, TODAY.plusDays(1), "10:30");
        ownerJdbc.update("update appointments set appointment_date = ? where id = ?::uuid", TODAY.minusDays(1), missed);
        assertThat(statusOf(visit)).isEqualTo("BOOKED");
        assertThat(appointmentJobs.markOverdueNoShows()).isEqualTo(1);
        assertThat(statusOf(visit)).isEqualTo("OVERDUE");
    }

    // -- access --------------------------------------------------------------

    @Test
    void anotherClinicCannotSeeOrActOnARecallAndASignInIsRequired() throws Exception {
        String visit = ashasRecallVisit();
        String recall = recallOf(visit);

        mockMvc.perform(get("/api/v1/recalls/" + recall + "/contacts")
                .header(HttpHeaders.AUTHORIZATION, bearer(doctorB))).andExpect(status().isNotFound());
        onRecall(doctorB, recall, "contacts", "{\"channel\":\"PHONE\",\"outcome\":\"DECLINED\"}")
                .andExpect(status().isNotFound());
        onRecall(doctorB, recall, "snooze", until(IN_A_WEEK)).andExpect(status().isNotFound());
        onRecall(doctorB, recall, "complete", "{}").andExpect(status().isNotFound());
        onRecall(doctorB, recall, "reopen", "{}").andExpect(status().isNotFound());
        for (String action : List.of("contacts", "snooze", "complete", "reopen")) {
            mockMvc.perform(post("/api/v1/recalls/" + recall + "/" + action)
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        }
        assertThat(statusOf(visit)).isEqualTo("UPCOMING");
    }

    @Test
    void theContactLogIsIsolatedByClinicAndCannotBeRewrittenByTheApplication() {
        assertThat(ownerJdbc.queryForObject("""
                select relrowsecurity from pg_class where relname = 'patient_recall_contacts'
                """, Boolean.class)).isTrue();
        for (String privilege : List.of("UPDATE", "DELETE")) {
            assertThat(ownerJdbc.queryForObject(
                    "select has_table_privilege('clinicpilot_app', 'patient_recall_contacts', ?)",
                    Boolean.class, privilege)).isFalse();
        }
    }
}
