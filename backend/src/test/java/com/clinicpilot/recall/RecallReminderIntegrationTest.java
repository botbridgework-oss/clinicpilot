package com.clinicpilot.recall;

import static com.clinicpilot.support.TestClockConfig.NOW;
import static com.clinicpilot.support.TestClockConfig.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.clinicpilot.notification.NotificationDispatcher.Summary;
import com.clinicpilot.notification.NotificationJobs;
import com.clinicpilot.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * WhatsApp recall reminders end to end against the real PostgreSQL schema,
 * with the mock provider (demo mode): when a reminder is scheduled, what it
 * says, consent, one reminder per recall, withdrawal when the patient books,
 * simulated sending and the message history. Nothing leaves the machine.
 * The clock is frozen at 10:00 on {@code TODAY}; both jobs are run by hand.
 */
@TestPropertySource(properties = {
        "clinicpilot.whatsapp.provider=mock",
        "clinicpilot.whatsapp.poll-interval=1h",
        "clinicpilot.recalls.status-refresh-initial-delay=1h",
        "clinicpilot.recalls.status-refresh-interval=1h"})
class RecallReminderIntegrationTest extends IntegrationTestBase {

    private static final String APPOINTMENTS = "/api/v1/appointments";
    private static final LocalDate IN_A_WEEK = TODAY.plusDays(7);

    @Autowired
    private RecallJobs recallJobs;

    @Autowired
    private NotificationJobs notificationJobs;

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

    private static Instant sendTimeOn(LocalDate date) {
        return date.atTime(10, 0).atZone(NOW.getZone()).toInstant();
    }

    /** Pretends the reminder's send time has arrived. */
    private void makeDue(String appointmentId) {
        ownerJdbc.update("""
                update notifications set scheduled_at = ?
                where appointment_id = ?::uuid and type = 'FOLLOW_UP' and status = 'PENDING'
                """, Timestamp.from(NOW.toInstant().minusSeconds(60)), appointmentId);
    }

    // -- scheduling ----------------------------------------------------------

    @Test
    void aFollowUpSchedulesOneReminderTheChosenNumberOfDaysBefore() throws Exception {
        String visit = visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:15", IN_A_WEEK,
                "Confidential synthetic note: bring the biopsy report", 2);

        List<Map<String, Object>> reminders = remindersOf(visit);
        assertThat(reminders).hasSize(1);
        Map<String, Object> reminder = reminders.get(0);
        assertThat(reminder.get("status")).isEqualTo("PENDING");
        assertThat(((Timestamp) reminder.get("scheduled_at")).toInstant())
                .isEqualTo(sendTimeOn(IN_A_WEEK.minusDays(2)));
        assertThat(reminder.get("template_name")).isEqualTo("follow_up_reminder");
        assertThat(reminder.get("recipient_phone")).isEqualTo("+910000000111");
        // Name, clinic, date and the clinic's phone only: never the instructions or anything clinical.
        JsonNode params = json((String) reminder.get("params"));
        assertThat(params).extracting(JsonNode::asText)
                .containsExactly("Asha Synthetic", "Synthetic Clinic A", "Mon, 22 Mar 2027", "+910000000100");
        assertThat((String) reminder.get("params")).doesNotContain("biopsy");
    }

    @Test
    void theReminderCanGoOutOnTheFollowUpDateItself() throws Exception {
        String visit = visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:15", IN_A_WEEK, null, 0);

        assertThat(((Timestamp) remindersOf(visit).get(0).get("scheduled_at")).toInstant())
                .isEqualTo(sendTimeOn(IN_A_WEEK));
    }

    @Test
    void changingOnlyTheReminderTimingReschedulesIt() throws Exception {
        String visit = visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:15", IN_A_WEEK, null, 2);

        mockMvc.perform(put(APPOINTMENTS + "/" + visit + "/follow-up")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"required\":true,\"followUpDate\":\"" + IN_A_WEEK + "\",\"reminderDaysBefore\":1}"))
                .andExpect(status().isOk());

        List<Map<String, Object>> reminders = remindersOf(visit);
        assertThat(reminders).extracting(row -> row.get("status")).containsExactly("CANCELLED", "PENDING");
        assertThat(((Timestamp) reminders.get(1).get("scheduled_at")).toInstant())
                .isEqualTo(sendTimeOn(IN_A_WEEK.minusDays(1)));
    }

    // -- consent -------------------------------------------------------------

    @Test
    void aPatientWhoHasNotAgreedGetsNoReminderUntilTheyAgree() throws Exception {
        String visit = visitWithFollowUp(doctorA, ravi, DOCTOR_A, "10:15", IN_A_WEEK, null, 1);
        assertThat(remindersOf(visit)).isEmpty();
        assertThat(recallJobs.syncReminders().queued()).isZero();
        assertThat(remindersOf(visit)).isEmpty();

        ownerJdbc.update("update patients set whatsapp_opt_in = true, whatsapp_opt_in_at = now() where id = ?::uuid",
                ravi);

        assertThat(recallJobs.syncReminders().queued()).isEqualTo(1);
        assertThat(remindersOf(visit)).extracting(row -> row.get("status")).containsExactly("PENDING");
    }

    @Test
    void consentIsCheckedAgainWhenTheReminderIsSent() throws Exception {
        String visit = visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:15", IN_A_WEEK, null, 1);
        ownerJdbc.update("update patients set whatsapp_opt_in = false, whatsapp_opt_in_at = null where id = ?::uuid",
                asha);
        makeDue(visit);

        Summary summary = notificationJobs.runOnce();

        assertThat(summary.sent()).isZero();
        Map<String, Object> reminder = remindersOf(visit).get(0);
        assertThat(reminder.get("status")).isEqualTo("CANCELLED");
        assertThat(reminder.get("wa_message_id")).isNull();
    }

    // -- one reminder per recall ---------------------------------------------

    @Test
    void runningTheJobAgainNeverQueuesASecondReminder() throws Exception {
        String visit = visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:15", IN_A_WEEK, null, 1);

        recallJobs.refreshStatuses();
        assertThat(recallJobs.syncReminders()).isEqualTo(new RecallReminderService.Result(0, 0));
        assertThat(recallJobs.syncReminders()).isEqualTo(new RecallReminderService.Result(0, 0));

        assertThat(remindersOf(visit)).hasSize(1);
    }

    @Test
    void aReminderThatHasGoneOutIsNotSentAgain() throws Exception {
        String visit = visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:15", IN_A_WEEK, null, 1);
        makeDue(visit);
        assertThat(notificationJobs.runOnce().sent()).isEqualTo(1);

        recallJobs.refreshStatuses();
        recallJobs.syncReminders();
        assertThat(notificationJobs.runOnce().sent()).isZero();

        assertThat(remindersOf(visit)).extracting(row -> row.get("status")).containsExactly("SENT");
    }

    @Test
    void theDatabaseItselfRefusesASecondLiveReminderForTheSameRecall() throws Exception {
        String visit = visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:15", IN_A_WEEK, null, 1);

        assertThatThrownBy(() -> ownerJdbc.update("""
                insert into notifications (clinic_id, patient_id, appointment_id, type, channel, recipient_phone,
                                           template_name, template_language, template_params, scheduled_at)
                select clinic_id, patient_id, appointment_id, type, channel, recipient_phone, template_name,
                       template_language, template_params, scheduled_at
                from notifications where appointment_id = ?::uuid and type = 'FOLLOW_UP'
                """, visit))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("notifications_one_per_appointment_and_type_key");
    }

    // -- following the patient -----------------------------------------------

    @Test
    void aPatientWhoBooksIsNotRemindedAndIsRemindedAgainIfTheBookingIsCancelled() throws Exception {
        String visit = visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:15", IN_A_WEEK, null, 1);

        String booking = book(receptionistA, asha, DOCTOR_A, TODAY.plusDays(3), "10:30");
        // Done as part of the booking; nothing is left for the job.
        recallJobs.refreshStatuses();
        assertThat(recallJobs.syncReminders()).isEqualTo(new RecallReminderService.Result(0, 0));

        Map<String, Object> withdrawn = remindersOf(visit).get(0);
        assertThat(withdrawn.get("status")).isEqualTo("CANCELLED");
        assertThat(withdrawn.get("error_message")).isEqualTo(RecallReminderService.NO_LONGER_NEEDED);

        act(receptionistA, booking, "cancel", "{\"reason\":\"Patient asked to cancel\"}");
        recallJobs.refreshStatuses();
        assertThat(recallJobs.syncReminders()).isEqualTo(new RecallReminderService.Result(0, 0));

        assertThat(remindersOf(visit)).extracting(row -> row.get("status")).containsExactly("CANCELLED", "PENDING");
    }

    @Test
    void anOverdueRecallIsNotReminded() throws Exception {
        String visit = visitWithFollowUp(doctorA, ravi, DOCTOR_A, "10:15", IN_A_WEEK, null, 1);
        // The date slips into the past while the patient had not agreed; then they agree.
        ownerJdbc.update("update patient_recalls set follow_up_date = ? where appointment_id = ?::uuid",
                TODAY.minusDays(2), visit);
        ownerJdbc.update("update appointments set follow_up_date = null where id = ?::uuid", visit);
        ownerJdbc.update("update patients set whatsapp_opt_in = true, whatsapp_opt_in_at = now() where id = ?::uuid",
                ravi);

        recallJobs.refreshStatuses();
        assertThat(recallJobs.syncReminders().queued()).isZero();

        assertThat(remindersOf(visit)).isEmpty();
    }

    // -- demo mode and the message history -----------------------------------

    @Test
    void inDemoModeTheReminderIsSimulatedAndRecordedInTheMessageHistory() throws Exception {
        String visit = visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:15", IN_A_WEEK, null, 1);
        makeDue(visit);

        Summary summary = notificationJobs.runOnce();

        assertThat(summary.sent()).isEqualTo(1);
        Map<String, Object> reminder = remindersOf(visit).get(0);
        assertThat(reminder.get("status")).isEqualTo("SENT");
        assertThat((String) reminder.get("wa_message_id")).isNotBlank();
        assertThat((String) reminder.get("provider_response")).contains("Simulated");

        // The existing message history lists it, for the front desk as well.
        String history = mockMvc.perform(get("/api/v1/notifications")
                        .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(history).contains("FOLLOW_UP").contains(reminder.get("id").toString());

        // And the recall dashboard shows where the reminder stands.
        mockMvc.perform(get("/api/v1/recalls").param("q", "Asha")
                        .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].reminderStatus").value("SENT"))
                .andExpect(jsonPath("$.items[0].reminderSentAt").exists());
    }

    @Test
    void theDashboardShowsAScheduledReminderAndNoneWithoutConsent() throws Exception {
        visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:15", IN_A_WEEK, null, 1);
        visitWithFollowUp(doctorA, ravi, DOCTOR_A, "10:30", IN_A_WEEK, null, 1);

        mockMvc.perform(get("/api/v1/recalls").param("q", "Asha")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                .andExpect(jsonPath("$.items[0].reminderStatus").value("PENDING"))
                .andExpect(jsonPath("$.items[0].reminderScheduledAt")
                        .value(sendTimeOn(IN_A_WEEK.minusDays(1)).toString()));
        mockMvc.perform(get("/api/v1/recalls").param("q", "Ravi")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                .andExpect(jsonPath("$.items[0].reminderStatus").doesNotExist())
                .andExpect(jsonPath("$.items[0].doNotContact").value(true));
    }

    // -- clinics -------------------------------------------------------------

    @Test
    void eachClinicsRemindersCarryItsOwnNameAndStayInItsOwnHistory() throws Exception {
        String visitA = visitWithFollowUp(doctorA, asha, DOCTOR_A, "10:15", IN_A_WEEK, null, 1);
        String bela = registerPatient(doctorB, "Bela Synthetic", "0000000211", true);
        String visitB = visitWithFollowUp(doctorB, bela, DOCTOR_B, "10:15", IN_A_WEEK, null, 1);

        Map<String, Object> reminderB = remindersOf(visitB).get(0);
        assertThat(reminderB.get("clinic_id")).isEqualTo(CLINIC_B);
        assertThat((String) reminderB.get("params")).contains("Synthetic Clinic B").doesNotContain("Clinic A");
        assertThat(remindersOf(visitA).get(0).get("clinic_id")).isEqualTo(CLINIC_A);

        String historyA = mockMvc.perform(get("/api/v1/notifications")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(historyA).doesNotContain(reminderB.get("id").toString());
    }
}
