package com.clinicpilot.notification;

import static com.clinicpilot.support.TestClockConfig.NOW;
import static com.clinicpilot.support.TestClockConfig.TODAY;
import static com.clinicpilot.support.TestClockConfig.TOMORROW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Duration;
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
import com.clinicpilot.notification.provider.MockWhatsAppProvider;
import com.clinicpilot.notification.provider.WhatsAppProvider;
import com.clinicpilot.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * The whole WhatsApp workflow in mock mode against the real PostgreSQL
 * schema: booking queues messages, the job sends them once, failures are
 * retried or reported, and consent is respected. Nothing leaves the machine.
 * The clock is frozen at 10:00 on {@code TODAY}; the scheduler is effectively
 * off (one-hour interval) and the job is run by hand.
 */
@TestPropertySource(properties = {
        "clinicpilot.whatsapp.provider=mock",
        "clinicpilot.whatsapp.poll-interval=1h"})
class NotificationWorkflowIntegrationTest extends IntegrationTestBase {

    private static final String APPOINTMENTS = "/api/v1/appointments";
    private static final String NOTIFICATIONS = "/api/v1/notifications";

    @Autowired
    private NotificationJobs jobs;

    @Autowired
    private WhatsAppProvider provider;

    @Autowired
    private DeliveryReportService deliveryReports;

    private String receptionistA;
    private String doctorA;
    private String doctorB;

    /** Opted in to WhatsApp. */
    private String asha;
    /** Not opted in. */
    private String ravi;

    @BeforeEach
    void arrange() throws Exception {
        for (int weekday = 1; weekday <= 7; weekday++) {
            insertSession(CLINIC_A, DOCTOR_A, weekday);
            insertSession(CLINIC_B, DOCTOR_B, weekday);
        }
        receptionistA = tokenFor(RECEPTIONIST_A_PHONE);
        doctorA = tokenFor(DOCTOR_A_PHONE);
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
        Map<String, Object> body = Map.of(
                "fullName", name, "phone", phone, "gender", "OTHER", "whatsappOptIn", optIn);
        return json(mockMvc.perform(post("/api/v1/patients")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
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
        body.put("reason", "Confidential synthetic reason: chest pain");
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

    /** type -> row, for one appointment. */
    private Map<String, Map<String, Object>> messagesOf(String appointmentId) {
        Map<String, Map<String, Object>> byType = new LinkedHashMap<>();
        ownerJdbc.queryForList("""
                select id, type, status, scheduled_at, attempts, wa_message_id, provider_response, error_code, error_message,
                       template_name, template_params::text as params, recipient_phone, clinic_id
                from notifications where appointment_id = ?::uuid order by scheduled_at
                """, appointmentId).forEach(row -> byType.put((String) row.get("type"), row));
        return byType;
    }

    private static Instant instantOf(Object timestamp) {
        return ((Timestamp) timestamp).toInstant();
    }

    // -- queueing ------------------------------------------------------------

    @Test
    void bookingQueuesAConfirmationNowAndAReminderADayBefore() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TOMORROW, "11:00");

        Map<String, Map<String, Object>> messages = messagesOf(appointment);
        assertThat(messages).containsOnlyKeys("APPOINTMENT_CONFIRMATION", "APPOINTMENT_REMINDER");

        Map<String, Object> confirmation = messages.get("APPOINTMENT_CONFIRMATION");
        assertThat(confirmation.get("status")).isEqualTo("PENDING");
        assertThat(instantOf(confirmation.get("scheduled_at"))).isEqualTo(NOW.toInstant());
        assertThat(confirmation.get("template_name")).isEqualTo("appointment_confirmation");
        assertThat(confirmation.get("recipient_phone")).isEqualTo("+910000000111");
        assertThat(confirmation.get("clinic_id")).isEqualTo(CLINIC_A);
        assertThat(json((String) confirmation.get("params")))
                .extracting(JsonNode::asText)
                .containsExactly("Asha Synthetic", "Synthetic Clinic A", "Tue, 16 Mar 2027", "11:00 AM");

        Map<String, Object> reminder = messages.get("APPOINTMENT_REMINDER");
        assertThat(reminder.get("status")).isEqualTo("PENDING");
        assertThat(instantOf(reminder.get("scheduled_at")))
                .isEqualTo(TOMORROW.atTime(11, 0).atZone(NOW.getZone()).toInstant().minus(Duration.ofHours(24)));
    }

    @Test
    void messagesNeverCarryTheReasonForTheVisit() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TOMORROW, "11:00");

        assertThat(ownerJdbc.queryForList(
                "select template_params::text from notifications where appointment_id = ?::uuid",
                String.class, appointment))
                .isNotEmpty()
                .allSatisfy(params -> assertThat(params).doesNotContainIgnoringCase("chest")
                        .doesNotContainIgnoringCase("reason").doesNotContain("Dr."));
    }

    @Test
    void anAppointmentBookedInsideTheReminderWindowGetsOnlyAConfirmation() throws Exception {
        // 10:00 now; a 12:00 appointment today would have been reminded yesterday.
        String appointment = book(receptionistA, asha, DOCTOR_A, TODAY, "12:00");

        assertThat(messagesOf(appointment)).containsOnlyKeys("APPOINTMENT_CONFIRMATION");
    }

    @Test
    void nothingIsQueuedWithoutConsentOrForAWalkIn() throws Exception {
        String noConsent = book(receptionistA, ravi, DOCTOR_A, TOMORROW, "11:00");
        assertThat(messagesOf(noConsent)).isEmpty();

        mockMvc.perform(post(APPOINTMENTS)
                        .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "patientId", asha, "doctorId", DOCTOR_A.toString(), "type", "WALK_IN"))))
                .andExpect(status().isCreated());
        assertThat(ownerJdbc.queryForObject("select count(*) from notifications", Long.class)).isZero();
    }

    // -- sending and duplicate prevention ------------------------------------

    @Test
    void theJobSendsWhatIsDueExactlyOnce() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TOMORROW, "11:00");

        assertThat(jobs.runOnce()).isEqualTo(new Summary(1, 0, 0, 0));

        Map<String, Map<String, Object>> messages = messagesOf(appointment);
        Map<String, Object> confirmation = messages.get("APPOINTMENT_CONFIRMATION");
        assertThat(confirmation.get("status")).isIn("SENT", "DELIVERED");
        assertThat((String) confirmation.get("wa_message_id")).startsWith(MockWhatsAppProvider.ID_PREFIX);
        assertThat((String) confirmation.get("provider_response")).startsWith("Simulated:");
        assertThat(confirmation.get("attempts")).isEqualTo(1);
        // The reminder is not due until its own time.
        assertThat(messages.get("APPOINTMENT_REMINDER").get("status")).isEqualTo("PENDING");

        // Running the job again sends nothing more.
        assertThat(jobs.runOnce().total()).isZero();
        assertThat(jobs.runOnce().total()).isZero();
        assertThat(messagesOf(appointment).get("APPOINTMENT_CONFIRMATION").get("wa_message_id"))
                .isEqualTo(confirmation.get("wa_message_id"));
    }

    @Test
    void theDatabaseRefusesASecondLiveMessageOfTheSameTypeForAnAppointment() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TOMORROW, "11:00");

        assertThatThrownBy(() -> ownerJdbc.update("""
                insert into notifications (clinic_id, patient_id, appointment_id, type, recipient_phone,
                                           template_name, scheduled_at)
                values (?, ?::uuid, ?::uuid, 'APPOINTMENT_CONFIRMATION', '+910000000111',
                        'appointment_confirmation', now())
                """, CLINIC_A, asha, appointment))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("notifications_one_per_appointment_and_type_key");
    }

    @Test
    void theMockReportsDeliveryThroughTheSamePathAsTheRealWebhook() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TOMORROW, "11:00");
        jobs.runOnce();

        jobs.deliverMockMessages((MockWhatsAppProvider) provider, Instant.now().plusSeconds(30));

        Map<String, Object> row = ownerJdbc.queryForMap(
                "select status, delivered_at from notifications where appointment_id = ?::uuid "
                        + "and type = 'APPOINTMENT_CONFIRMATION'", appointment);
        assertThat(row.get("status")).isEqualTo("DELIVERED");
        assertThat(row.get("delivered_at")).isNotNull();
    }

    // -- consent, opt-out and cancellation -----------------------------------

    @Test
    void cancellingAnAppointmentCancelsItsUnsentMessages() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TOMORROW, "11:00");

        act(receptionistA, appointment, "cancel", "{\"reason\":\"Patient asked\"}");

        assertThat(messagesOf(appointment).values()).extracting(row -> row.get("status"))
                .containsOnly("CANCELLED");
        assertThat(jobs.runOnce().total()).isZero();
    }

    @Test
    void aPatientWhoWithdrawsConsentAfterBookingIsNotMessaged() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TOMORROW, "11:00");
        ownerJdbc.update("update patients set whatsapp_opt_in = false, whatsapp_opt_in_at = null where id = ?::uuid",
                asha);

        assertThat(jobs.runOnce()).isEqualTo(new Summary(0, 0, 0, 1));

        Map<String, Object> confirmation = messagesOf(appointment).get("APPOINTMENT_CONFIRMATION");
        assertThat(confirmation.get("status")).isEqualTo("CANCELLED");
        assertThat(confirmation.get("wa_message_id")).isNull();
    }

    @Test
    void aStopReplyOptsThePhoneOutInEveryClinicAndCancelsUnsentMessages() throws Exception {
        String ashaAtB = registerPatient(doctorB, "Asha Synthetic", "0000000111", true);
        String appointment = book(receptionistA, asha, DOCTOR_A, TOMORROW, "11:00");

        // The sender arrives as WhatsApp reports it: digits, no plus sign.
        assertThat(deliveryReports.optOut("910000000111")).isEqualTo(2);

        assertThat(ownerJdbc.queryForList(
                "select whatsapp_opt_in from patients where id in (?::uuid, ?::uuid)", Boolean.class, asha, ashaAtB))
                .containsExactly(false, false);
        assertThat(messagesOf(appointment).values()).extracting(row -> row.get("status"))
                .containsOnly("CANCELLED");
        assertThat(ownerJdbc.queryForObject(
                "select count(*) from audit_logs where action = 'PATIENT_WHATSAPP_OPT_OUT'", Long.class))
                .isEqualTo(2);
        // Other patients are untouched, and a second STOP changes nothing.
        assertThat(deliveryReports.optOut("910000000111")).isZero();
        assertThat(jobs.runOnce().total()).isZero();
    }

    // -- failures and retries ------------------------------------------------

    @Test
    void aTemporaryFailureGoesBackInTheQueueForLater() throws Exception {
        String flaky = registerPatient(receptionistA, "Flaky Synthetic", "0000000998", true);
        String appointment = book(receptionistA, flaky, DOCTOR_A, TOMORROW, "11:15");

        assertThat(jobs.runOnce()).isEqualTo(new Summary(0, 1, 0, 0));

        Map<String, Object> confirmation = messagesOf(appointment).get("APPOINTMENT_CONFIRMATION");
        assertThat(confirmation.get("status")).isEqualTo("PENDING");
        assertThat(confirmation.get("attempts")).isEqualTo(1);
        assertThat(confirmation.get("error_code")).isEqualTo("131016");
        assertThat(instantOf(confirmation.get("scheduled_at"))).isEqualTo(NOW.toInstant().plus(Duration.ofMinutes(1)));
        // Not due again yet, so an immediate second run leaves it alone.
        assertThat(jobs.runOnce().total()).isZero();
    }

    @Test
    void aFailedMessageIsShownWithItsErrorAndCanBeRetriedByStaff() throws Exception {
        String unreachable = registerPatient(receptionistA, "Unreachable Synthetic", "0000000999", true);
        String appointment = book(receptionistA, unreachable, DOCTOR_A, TOMORROW, "11:30");
        assertThat(jobs.runOnce()).isEqualTo(new Summary(0, 0, 1, 0));

        String failedId = messagesOf(appointment).get("APPOINTMENT_CONFIRMATION").get("id").toString();
        mockMvc.perform(get(NOTIFICATIONS).param("status", "FAILED")
                        .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(failedId))
                .andExpect(jsonPath("$.items[0].patient.fullName").value("Unreachable Synthetic"))
                .andExpect(jsonPath("$.items[0].errorCode").value("131026"))
                .andExpect(jsonPath("$.items[0].attempts").value(1));

        // The number is corrected, then staff press retry.
        ownerJdbc.update("update patients set phone = '+910000000777' where id = ?::uuid", unreachable);
        mockMvc.perform(post(NOTIFICATIONS + "/" + failedId + "/retry")
                        .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.attempts").value(0))
                .andExpect(jsonPath("$.errorCode").doesNotExist());

        assertThat(jobs.runOnce()).isEqualTo(new Summary(1, 0, 0, 0));
        Map<String, Object> confirmation = messagesOf(appointment).get("APPOINTMENT_CONFIRMATION");
        assertThat(confirmation.get("status")).isIn("SENT", "DELIVERED");
        assertThat(confirmation.get("recipient_phone")).isEqualTo("+910000000777");
        assertThat(ownerJdbc.queryForObject(
                "select count(*) from audit_logs where action = 'NOTIFICATION_RETRIED'", Long.class)).isEqualTo(1);
    }

    @Test
    void retryIsRefusedForAMessageThatHasNotFailedOrAPatientWhoOptedOut() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TOMORROW, "11:00");
        String pendingId = messagesOf(appointment).get("APPOINTMENT_REMINDER").get("id").toString();

        mockMvc.perform(post(NOTIFICATIONS + "/" + pendingId + "/retry")
                        .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_FAILED"));

        ownerJdbc.update("update notifications set status = 'FAILED', error_code = 'TEST' where id = ?::uuid", pendingId);
        ownerJdbc.update("update patients set whatsapp_opt_in = false, whatsapp_opt_in_at = null where id = ?::uuid",
                asha);
        mockMvc.perform(post(NOTIFICATIONS + "/" + pendingId + "/retry")
                        .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_CONSENT"));
    }

    @Test
    void aMessageInterruptedMidSendIsMarkedFailedAndNotResent() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TOMORROW, "11:00");
        // As if the server stopped 20 minutes ago, right after claiming it.
        ownerJdbc.update("""
                update notifications set status = 'SENDING', attempts = 1, last_attempt_at = ?
                where appointment_id = ?::uuid and type = 'APPOINTMENT_CONFIRMATION'
                """, Timestamp.from(NOW.toInstant().minus(Duration.ofMinutes(20))), appointment);

        assertThat(jobs.runOnce().total()).isZero();

        Map<String, Object> confirmation = messagesOf(appointment).get("APPOINTMENT_CONFIRMATION");
        assertThat(confirmation.get("status")).isEqualTo("FAILED");
        assertThat(confirmation.get("error_code")).isEqualTo("INTERRUPTED");
        assertThat(confirmation.get("wa_message_id")).isNull();
    }

    // -- follow-up -----------------------------------------------------------

    @Test
    void completingAVisitWithAFollowUpDateQueuesAReminderForTheDayBefore() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TODAY, "10:15");
        act(receptionistA, appointment, "check-in", null);
        LocalDate followUp = TODAY.plusDays(7);

        act(doctorA, appointment, "complete", "{\"followUpDate\":\"" + followUp + "\"}");

        assertThat(ownerJdbc.queryForObject(
                "select follow_up_date from appointments where id = ?::uuid", java.sql.Date.class, appointment)
                .toLocalDate()).isEqualTo(followUp);
        Map<String, Object> message = messagesOf(appointment).get("FOLLOW_UP");
        assertThat(message.get("status")).isEqualTo("PENDING");
        assertThat(message.get("template_name")).isEqualTo("follow_up_reminder");
        assertThat(instantOf(message.get("scheduled_at")))
                .isEqualTo(followUp.minusDays(1).atTime(10, 0).atZone(NOW.getZone()).toInstant());
        assertThat(json((String) message.get("params"))).extracting(JsonNode::asText)
                .containsExactly("Asha Synthetic", "Synthetic Clinic A", "Mon, 22 Mar 2027", "+910000000100");
    }

    @Test
    void aFollowUpDateMustBeInTheFutureAndCompletingWithoutOneQueuesNothing() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TODAY, "10:15");
        act(receptionistA, appointment, "check-in", null);

        mockMvc.perform(post(APPOINTMENTS + "/" + appointment + "/complete")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"followUpDate\":\"" + TODAY + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("followUpDate"));

        act(doctorA, appointment, "complete", null);
        assertThat(messagesOf(appointment)).doesNotContainKey("FOLLOW_UP");
    }

    @Test
    void changingTheFollowUpDateReplacesTheQueuedReminderAndWithdrawingItCancelsIt() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TODAY, "10:15");
        act(receptionistA, appointment, "check-in", null);
        act(doctorA, appointment, "complete", "{\"followUpDate\":\"" + TODAY.plusDays(7) + "\"}");
        LocalDate moved = TODAY.plusDays(10);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put(APPOINTMENTS + "/" + appointment + "/follow-up")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"required\":true,\"followUpDate\":\"" + moved + "\",\"reminderDaysBefore\":1}"))
                .andExpect(status().isOk());

        String followUps = """
                select status, scheduled_at from notifications
                where appointment_id = ?::uuid and type = 'FOLLOW_UP' order by created_at, scheduled_at
                """;
        List<Map<String, Object>> afterMove = ownerJdbc.queryForList(followUps, appointment);
        assertThat(afterMove).extracting(row -> row.get("status")).containsExactly("CANCELLED", "PENDING");
        assertThat(instantOf(afterMove.get(1).get("scheduled_at")))
                .isEqualTo(moved.minusDays(1).atTime(10, 0).atZone(NOW.getZone()).toInstant());

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put(APPOINTMENTS + "/" + appointment + "/follow-up")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"required\":false}"))
                .andExpect(status().isOk());

        assertThat(ownerJdbc.queryForList(followUps, appointment))
                .extracting(row -> row.get("status")).containsExactly("CANCELLED", "CANCELLED");
    }

    // -- history and access --------------------------------------------------

    @Test
    void historyIsFilteredPagedAndLimitedToTheClinic() throws Exception {
        book(receptionistA, asha, DOCTOR_A, TOMORROW, "11:00");
        String ashaAtB = registerPatient(doctorB, "Beta Synthetic", "0000000211", true);
        book(doctorB, ashaAtB, DOCTOR_B, TOMORROW, "11:00");

        mockMvc.perform(get(NOTIFICATIONS).header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.items[*].patient.fullName", contains("Asha Synthetic", "Asha Synthetic")));

        mockMvc.perform(get(NOTIFICATIONS).param("type", "APPOINTMENT_REMINDER")
                        .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].type").value("APPOINTMENT_REMINDER"));

        mockMvc.perform(get(NOTIFICATIONS).param("size", "1").param("page", "1")
                        .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.totalPages").value(2));

        mockMvc.perform(get(NOTIFICATIONS).header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.items[*].patient.fullName", contains("Beta Synthetic", "Beta Synthetic")));

        mockMvc.perform(get(NOTIFICATIONS)).andExpect(status().isUnauthorized());
    }

    @Test
    void anotherClinicCannotRetryAMessage() throws Exception {
        String appointment = book(receptionistA, asha, DOCTOR_A, TOMORROW, "11:00");
        String id = messagesOf(appointment).get("APPOINTMENT_CONFIRMATION").get("id").toString();
        ownerJdbc.update("update notifications set status = 'FAILED' where id = ?::uuid", id);

        mockMvc.perform(post(NOTIFICATIONS + "/" + id + "/retry").header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                .andExpect(status().isNotFound());
        assertThat(ownerJdbc.queryForObject(
                "select status from notifications where id = ?::uuid", String.class, id)).isEqualTo("FAILED");
    }

    @Test
    void theProviderEndpointSaysMockAndExposesNoCredentials() throws Exception {
        String body = mockMvc.perform(get(NOTIFICATIONS + "/provider")
                        .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("MOCK"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.simulated").value(true))
                .andReturn().getResponse().getContentAsString();

        assertThat(List.copyOf(objectMapper.readValue(body, Map.class).keySet()))
                .containsExactlyInAnyOrder("provider", "enabled", "simulated", "testMode");
    }

    @Test
    void theMetaWebhookDoesNotExistInMockMode() throws Exception {
        mockMvc.perform(get("/api/v1/webhooks/whatsapp").param("hub.mode", "subscribe")
                        .param("hub.verify_token", "anything").param("hub.challenge", "1"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/webhooks/whatsapp").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }
}
