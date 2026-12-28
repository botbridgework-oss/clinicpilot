package com.clinicpilot.notification.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import com.clinicpilot.support.IntegrationTestBase;
import com.clinicpilot.support.TestClockConfig;

/**
 * The Meta webhook with the Meta provider switched on. The credentials are
 * made up and nothing is ever sent: these tests only receive. The scheduler
 * is effectively off.
 */
@TestPropertySource(properties = {
        "clinicpilot.whatsapp.provider=meta",
        "clinicpilot.whatsapp.poll-interval=1h",
        "clinicpilot.whatsapp.meta.api-base-url=http://127.0.0.1:9",
        "clinicpilot.whatsapp.meta.api-version=v99.0",
        "clinicpilot.whatsapp.meta.phone-number-id=100000000000001",
        "clinicpilot.whatsapp.meta.access-token=synthetic-access-token",
        "clinicpilot.whatsapp.meta.app-secret=synthetic-app-secret",
        "clinicpilot.whatsapp.meta.webhook-verify-token=synthetic-verify-token"})
class MetaWebhookIntegrationTest extends IntegrationTestBase {

    private static final String WEBHOOK = "/api/v1/webhooks/whatsapp";
    private static final String SECRET = "synthetic-app-secret";

    private final UUID patientA = UUID.randomUUID();
    private final UUID patientB = UUID.randomUUID();
    private final UUID sentMessage = UUID.randomUUID();
    private final UUID pendingMessage = UUID.randomUUID();

    @BeforeEach
    void arrange() {
        // The same phone number is a patient at both clinics.
        insertPatient(patientA, CLINIC_A);
        insertPatient(patientB, CLINIC_B);
        insertMessage(sentMessage, CLINIC_A, patientA, "SENT", "wamid.SYNTHETIC_A");
        insertMessage(pendingMessage, CLINIC_B, patientB, "PENDING", null);
    }

    private void insertPatient(UUID id, UUID clinicId) {
        ownerJdbc.update("""
                insert into patients (id, clinic_id, patient_code, full_name, phone, gender,
                                      whatsapp_opt_in, whatsapp_opt_in_at)
                values (?, ?, 'P-000001', 'Asha Synthetic', '+910000000111', 'OTHER', true, now())
                """, id, clinicId);
    }

    /** A reminder needs an appointment, so each message gets one for tomorrow. */
    private void insertMessage(UUID id, UUID clinicId, UUID patientId, String status, String waMessageId) {
        UUID appointmentId = UUID.randomUUID();
        UUID doctorId = clinicId.equals(CLINIC_A) ? DOCTOR_A : DOCTOR_B;
        ownerJdbc.update("""
                insert into appointments (id, clinic_id, patient_id, doctor_id, appointment_date, slot_time, type)
                values (?, ?, ?, ?, ?, '11:00', 'SCHEDULED')
                """, appointmentId, clinicId, patientId, doctorId, java.sql.Date.valueOf(TestClockConfig.TOMORROW));
        ownerJdbc.update("""
                insert into notifications (id, clinic_id, patient_id, appointment_id, type, recipient_phone,
                                           template_name, scheduled_at, status, wa_message_id, attempts, sent_at)
                values (?, ?, ?, ?, 'APPOINTMENT_REMINDER', '+910000000111', 'appointment_reminder', now(), ?, ?, 1,
                        case when ? = 'SENT' then now() end)
                """, id, clinicId, patientId, appointmentId, status, waMessageId, status);
    }

    private ResultActions deliver(String json, String signature) throws Exception {
        var request = post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(json);
        if (signature != null) {
            request.header(MetaSignature.HEADER, signature);
        }
        return mockMvc.perform(request);
    }

    private ResultActions deliverSigned(String json) throws Exception {
        return deliver(json, MetaSignature.sign(json.getBytes(StandardCharsets.UTF_8), SECRET));
    }

    private static String statuses(String items) {
        return "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"1\",\"changes\":[{\"field\":"
                + "\"messages\",\"value\":{\"messaging_product\":\"whatsapp\",\"statuses\":[" + items + "]}}]}]}";
    }

    private static String reply(String from, String text) {
        return "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"1\",\"changes\":[{\"field\":"
                + "\"messages\",\"value\":{\"messaging_product\":\"whatsapp\",\"messages\":[{\"from\":\"" + from
                + "\",\"id\":\"wamid.IN\",\"timestamp\":\"1805000200\",\"type\":\"text\",\"text\":{\"body\":\""
                + text + "\"}}]}}]}]}";
    }

    private Map<String, Object> message(UUID id) {
        return ownerJdbc.queryForMap(
                "select status, delivered_at, read_at, error_code, error_message from notifications where id = ?", id);
    }

    // -- registration handshake ----------------------------------------------

    @Test
    void echoesTheChallengeWhenTheVerifyTokenMatches() throws Exception {
        mockMvc.perform(get(WEBHOOK).param("hub.mode", "subscribe")
                        .param("hub.verify_token", "synthetic-verify-token").param("hub.challenge", "1158201444"))
                .andExpect(status().isOk())
                .andExpect(content().string("1158201444"));
    }

    @Test
    void refusesTheHandshakeWithAWrongOrMissingToken() throws Exception {
        mockMvc.perform(get(WEBHOOK).param("hub.mode", "subscribe")
                        .param("hub.verify_token", "wrong").param("hub.challenge", "1"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(WEBHOOK).param("hub.mode", "subscribe").param("hub.challenge", "1"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(WEBHOOK)).andExpect(status().isForbidden());
    }

    // -- signature -----------------------------------------------------------

    @Test
    void refusesUnsignedOrWronglySignedCallsAndChangesNothing() throws Exception {
        String json = statuses("{\"id\":\"wamid.SYNTHETIC_A\",\"status\":\"delivered\",\"timestamp\":\"1805000005\"}");

        deliver(json, null).andExpect(status().isUnauthorized());
        deliver(json, "sha256=" + "0".repeat(64)).andExpect(status().isUnauthorized());
        deliver(json, MetaSignature.sign(json.getBytes(StandardCharsets.UTF_8), "another-secret"))
                .andExpect(status().isUnauthorized());
        // Signed for a different body.
        deliver(json, MetaSignature.sign("{}".getBytes(StandardCharsets.UTF_8), SECRET))
                .andExpect(status().isUnauthorized());

        assertThat(message(sentMessage).get("status")).isEqualTo("SENT");
    }

    // -- delivery reports ----------------------------------------------------

    @Test
    void recordsDeliveredThenRead() throws Exception {
        deliverSigned(statuses("{\"id\":\"wamid.SYNTHETIC_A\",\"status\":\"delivered\",\"timestamp\":\"1805000005\"}"))
                .andExpect(status().isOk());
        assertThat(message(sentMessage).get("status")).isEqualTo("DELIVERED");
        assertThat(message(sentMessage).get("delivered_at")).isNotNull();

        deliverSigned(statuses("{\"id\":\"wamid.SYNTHETIC_A\",\"status\":\"read\",\"timestamp\":\"1805000060\"}"))
                .andExpect(status().isOk());
        assertThat(message(sentMessage).get("status")).isEqualTo("READ");
        assertThat(message(sentMessage).get("read_at")).isNotNull();
    }

    @Test
    void aLateSentReportDoesNotUndoDelivered() throws Exception {
        deliverSigned(statuses(
                "{\"id\":\"wamid.SYNTHETIC_A\",\"status\":\"delivered\",\"timestamp\":\"1805000005\"},"
                        + "{\"id\":\"wamid.SYNTHETIC_A\",\"status\":\"sent\",\"timestamp\":\"1805000000\"}"))
                .andExpect(status().isOk());

        assertThat(message(sentMessage).get("status")).isEqualTo("DELIVERED");
    }

    @Test
    void recordsAFailureReportedAfterSendingWithItsCode() throws Exception {
        deliverSigned(statuses("{\"id\":\"wamid.SYNTHETIC_A\",\"status\":\"failed\",\"timestamp\":\"1805000100\","
                + "\"errors\":[{\"code\":131026,\"title\":\"Message undeliverable\"}]}"))
                .andExpect(status().isOk());

        Map<String, Object> row = message(sentMessage);
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("error_code")).isEqualTo("131026");
        assertThat(row.get("error_message")).isEqualTo("Message undeliverable");
    }

    @Test
    void acceptsReportsForUnknownMessagesWithoutChangingAnything() throws Exception {
        deliverSigned(statuses("{\"id\":\"wamid.NOT_OURS\",\"status\":\"delivered\",\"timestamp\":\"1805000005\"}"))
                .andExpect(status().isOk());

        assertThat(message(sentMessage).get("status")).isEqualTo("SENT");
    }

    // -- opt-out by reply ----------------------------------------------------

    @Test
    void aStopReplyWithdrawsConsentAtEveryClinicAndCancelsUnsentMessages() throws Exception {
        deliverSigned(reply("910000000111", "Stop")).andExpect(status().isOk());

        assertThat(ownerJdbc.queryForList("select whatsapp_opt_in from patients", Boolean.class))
                .containsExactly(false, false);
        assertThat(message(pendingMessage).get("status")).isEqualTo("CANCELLED");
        // A message already sent is history and stays as it is.
        assertThat(message(sentMessage).get("status")).isEqualTo("SENT");
    }

    @Test
    void anOrdinaryReplyChangesNothing() throws Exception {
        deliverSigned(reply("910000000111", "Thank you")).andExpect(status().isOk());

        assertThat(ownerJdbc.queryForList("select whatsapp_opt_in from patients", Boolean.class))
                .containsExactly(true, true);
        assertThat(message(pendingMessage).get("status")).isEqualTo("PENDING");
    }
}
