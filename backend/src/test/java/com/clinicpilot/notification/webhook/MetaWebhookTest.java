package com.clinicpilot.notification.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.clinicpilot.notification.DeliveryReportService;
import com.clinicpilot.notification.NotificationStatus;
import com.clinicpilot.notification.webhook.MetaWebhookPayload.DeliveryReport;
import com.clinicpilot.notification.webhook.MetaWebhookPayload.InboundText;
import com.clinicpilot.notification.webhook.MetaWebhookPayload.Parsed;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Signature checking and payload parsing for the Meta webhook. No database, no network. */
class MetaWebhookTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Nested
    class Signature {

        private static final String SECRET = "synthetic-app-secret";
        private final byte[] body = "{\"object\":\"whatsapp_business_account\"}".getBytes(StandardCharsets.UTF_8);

        @Test
        void matchesAKnownHmacSha256Value() {
            // RFC 4231, test case 2: key "Jefe", data "what do ya want for nothing?"
            assertThat(MetaSignature.sign("what do ya want for nothing?".getBytes(StandardCharsets.UTF_8), "Jefe"))
                    .isEqualTo("sha256=5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843");
        }

        @Test
        void acceptsTheSignatureOfTheExactBody() {
            assertThat(MetaSignature.isValid(body, MetaSignature.sign(body, SECRET), SECRET)).isTrue();
        }

        @Test
        void rejectsAChangedBodyAWrongSecretOrATamperedSignature() {
            String signature = MetaSignature.sign(body, SECRET);
            byte[] changed = "{\"object\":\"whatsapp_business_account\" }".getBytes(StandardCharsets.UTF_8);

            assertThat(MetaSignature.isValid(changed, signature, SECRET)).isFalse();
            assertThat(MetaSignature.isValid(body, MetaSignature.sign(body, "another-secret"), SECRET)).isFalse();
            assertThat(MetaSignature.isValid(body, signature.substring(0, signature.length() - 1) + "0", SECRET)
                    && MetaSignature.isValid(body, signature.substring(0, signature.length() - 1) + "1", SECRET))
                    .isFalse();
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"sha256=", "sha256=not-hex", "sha1=abcdef", "abcdef"})
        void rejectsMissingOrMalformedHeaders(String header) {
            assertThat(MetaSignature.isValid(body, header, SECRET)).isFalse();
        }

        @Test
        void rejectsEverythingWhenNoSecretIsConfigured() {
            assertThat(MetaSignature.isValid(body, MetaSignature.sign(body, "x"), "")).isFalse();
            assertThat(MetaSignature.isValid(body, MetaSignature.sign(body, "x"), null)).isFalse();
        }

        @Test
        void comparesVerifyTokensExactly() {
            assertThat(MetaSignature.sameText("token", "token")).isTrue();
            assertThat(MetaSignature.sameText("token", "Token")).isFalse();
            assertThat(MetaSignature.sameText(null, "token")).isFalse();
            assertThat(MetaSignature.sameText("token", null)).isFalse();
        }
    }

    @Nested
    class Payload {

        private Parsed parse(String json) throws Exception {
            return MetaWebhookPayload.parse(MAPPER.readTree(json));
        }

        private static String wrap(String value) {
            return """
                    {"object": "whatsapp_business_account",
                     "entry": [{"id": "200000000000001",
                                "changes": [{"field": "messages",
                                             "value": {"messaging_product": "whatsapp",
                                                       "metadata": {"display_phone_number": "910000000100",
                                                                    "phone_number_id": "100000000000001"},
                                                       %s}}]}]}
                    """.formatted(value);
        }

        @Test
        void readsSentDeliveredAndReadReports() throws Exception {
            Parsed parsed = parse(wrap("""
                    "statuses": [
                      {"id": "wamid.A", "status": "sent", "timestamp": "1805000000", "recipient_id": "910000000111"},
                      {"id": "wamid.A", "status": "delivered", "timestamp": "1805000005", "recipient_id": "910000000111"},
                      {"id": "wamid.B", "status": "read", "timestamp": "1805000060", "recipient_id": "910000000112"}
                    ]"""));

            assertThat(parsed.reports()).containsExactly(
                    new DeliveryReport("wamid.A", NotificationStatus.SENT, Instant.ofEpochSecond(1805000000L), null, null),
                    new DeliveryReport("wamid.A", NotificationStatus.DELIVERED, Instant.ofEpochSecond(1805000005L), null, null),
                    new DeliveryReport("wamid.B", NotificationStatus.READ, Instant.ofEpochSecond(1805000060L), null, null));
            assertThat(parsed.replies()).isEmpty();
        }

        @Test
        void skipsEntriesAboutAnotherBusinessAccountWhenOneIsConfigured() throws Exception {
            String json = wrap("""
                    "statuses": [{"id": "wamid.A", "status": "delivered", "timestamp": "1805000005"}],
                    "messages": [{"from": "910000000111", "type": "text", "text": {"body": "STOP"}}]""");

            Parsed ours = MetaWebhookPayload.parse(MAPPER.readTree(json), "200000000000001");
            Parsed someoneElses = MetaWebhookPayload.parse(MAPPER.readTree(json), "200000000000999");
            Parsed notConfigured = MetaWebhookPayload.parse(MAPPER.readTree(json), " ");

            assertThat(ours.reports()).hasSize(1);
            assertThat(ours.replies()).hasSize(1);
            assertThat(someoneElses.reports()).isEmpty();
            assertThat(someoneElses.replies()).isEmpty();
            assertThat(notConfigured.reports()).hasSize(1);
        }

        @Test
        void readsAFailureWithItsCodeAndReason() throws Exception {
            Parsed parsed = parse(wrap("""
                    "statuses": [
                      {"id": "wamid.C", "status": "failed", "timestamp": "1805000100", "recipient_id": "910000000113",
                       "errors": [{"code": 131026, "title": "Message undeliverable",
                                   "error_data": {"details": "Receiver is incapable of receiving this message"}}]}
                    ]"""));

            assertThat(parsed.reports()).containsExactly(new DeliveryReport("wamid.C", NotificationStatus.FAILED,
                    Instant.ofEpochSecond(1805000100L), "131026",
                    "Message undeliverable (Receiver is incapable of receiving this message)"));
        }

        @Test
        void readsTextAndButtonReplies() throws Exception {
            Parsed parsed = parse(wrap("""
                    "contacts": [{"profile": {"name": "Synthetic"}, "wa_id": "910000000111"}],
                    "messages": [
                      {"from": "910000000111", "id": "wamid.IN1", "timestamp": "1805000200", "type": "text",
                       "text": {"body": "STOP"}},
                      {"from": "910000000112", "id": "wamid.IN2", "timestamp": "1805000201", "type": "button",
                       "button": {"text": "Stop", "payload": "stop"}},
                      {"from": "910000000113", "id": "wamid.IN3", "timestamp": "1805000202", "type": "image",
                       "image": {"id": "1"}}
                    ]"""));

            assertThat(parsed.replies()).containsExactly(
                    new InboundText("910000000111", "STOP"), new InboundText("910000000112", "Stop"));
            assertThat(parsed.reports()).isEmpty();
        }

        @Test
        void ignoresUnknownStatusesOtherObjectsAndEmptyPayloads() throws Exception {
            assertThat(parse(wrap("""
                    "statuses": [{"id": "wamid.D", "status": "deleted", "timestamp": "1805000300"},
                                 {"status": "delivered", "timestamp": "1805000300"}]""")).reports()).isEmpty();
            assertThat(parse("{\"object\": \"page\", \"entry\": [{\"changes\": [{\"value\": {\"statuses\": "
                    + "[{\"id\": \"x\", \"status\": \"delivered\"}]}}]}]}").reports()).isEmpty();
            assertThat(parse("{}").reports()).isEmpty();
            assertThat(parse("{\"object\": \"whatsapp_business_account\"}").replies()).isEmpty();
        }
    }

    @Nested
    class OptOutWords {

        @ParameterizedTest
        @ValueSource(strings = {"STOP", "stop", " Stop ", "UNSUBSCRIBE", "opt out", "OptOut", "stop all"})
        void recognisesOptOutReplies(String text) {
            assertThat(DeliveryReportService.isOptOut(text)).isTrue();
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"Thanks", "Please stop calling me in the morning", "ok", "cancel my appointment"})
        void doesNotTreatOrdinaryRepliesAsOptOut(String text) {
            assertThat(DeliveryReportService.isOptOut(text)).isFalse();
        }
    }
}
