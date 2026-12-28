package com.clinicpilot.notification.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.clinicpilot.config.ClinicPilotProperties;
import com.clinicpilot.notification.provider.WhatsAppProvider.Accepted;
import com.clinicpilot.notification.provider.WhatsAppProvider.OutboundMessage;
import com.clinicpilot.notification.provider.WhatsAppProvider.Rejected;
import com.clinicpilot.notification.provider.WhatsAppProvider.SendResult;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The Meta client against a mock HTTP server: what it sends, and how it reads
 * each kind of answer. No network. Credentials and phone numbers are made up.
 *
 * <p>These tests pin the client to the request and response shapes as
 * documented by Meta; they cannot prove the live API agrees.
 */
class MetaWhatsAppProviderTest {

    private static final String URL = "https://graph.example.test/v99.0/100000000000001/messages";

    private static final OutboundMessage MESSAGE = new OutboundMessage(
            "+910000000111", "appointment_reminder", "en",
            List.of("Asha Synthetic", "Synthetic Clinic A", "Tue, 16 Mar 2027", "9:15 AM"));

    private MockRestServiceServer server;
    private MetaWhatsAppProvider provider;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        provider = new MetaWhatsAppProvider(builder,
                new ClinicPilotProperties.Meta("https://graph.example.test/", "v99.0", "100000000000001",
                        "synthetic-access-token", "synthetic-app-secret", "synthetic-verify-token", null, null),
                new ObjectMapper());
    }

    @Test
    void sendsATemplateMessageWithTheTokenAsABearerHeader() {
        server.expect(requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer synthetic-access-token"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {
                          "messaging_product": "whatsapp",
                          "recipient_type": "individual",
                          "to": "910000000111",
                          "type": "template",
                          "template": {
                            "name": "appointment_reminder",
                            "language": {"code": "en"},
                            "components": [{
                              "type": "body",
                              "parameters": [
                                {"type": "text", "text": "Asha Synthetic"},
                                {"type": "text", "text": "Synthetic Clinic A"},
                                {"type": "text", "text": "Tue, 16 Mar 2027"},
                                {"type": "text", "text": "9:15 AM"}
                              ]
                            }]
                          }
                        }
                        """, true))
                .andRespond(withSuccess("""
                        {
                          "messaging_product": "whatsapp",
                          "contacts": [{"input": "910000000111", "wa_id": "910000000111"}],
                          "messages": [{"id": "wamid.SYNTHETIC0001"}]
                        }
                        """, MediaType.APPLICATION_JSON));

        SendResult result = provider.send(MESSAGE);

        assertThat(result).isInstanceOf(Accepted.class);
        Accepted accepted = (Accepted) result;
        assertThat(accepted.providerMessageId()).isEqualTo("wamid.SYNTHETIC0001");
        assertThat(accepted.rawResponse()).startsWith("HTTP 200 {").contains("wamid.SYNTHETIC0001")
                .doesNotContain("synthetic-access-token");
        server.verify();
    }

    @Test
    void aTemplateWithoutParametersHasNoComponents() {
        assertThat(MetaWhatsAppProvider.requestBody(new OutboundMessage("+910000000111", "hello", "en", List.of()))
                .get("template").toString()).doesNotContain("components");
    }

    @Test
    void anUndeliverableNumberIsAPermanentFailure() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"error": {"message": "(#131026) Message undeliverable", "type": "OAuthException",
                                   "code": 131026, "error_data": {"messaging_product": "whatsapp",
                                   "details": "Receiver is incapable of receiving this message"},
                                   "fbtrace_id": "SYNTHETICTRACE"}}
                        """));

        Rejected rejected = (Rejected) provider.send(MESSAGE);

        assertThat(rejected.code()).isEqualTo("131026");
        assertThat(rejected.retryable()).isFalse();
        assertThat(rejected.message())
                .isEqualTo("(#131026) Message undeliverable (Receiver is incapable of receiving this message)");
        assertThat(rejected.rawResponse()).startsWith("HTTP 400 {").contains("131026", "SYNTHETICTRACE");
    }

    @Test
    void inTestModeEveryMessageGoesToTheTestRecipientAndNeverToThePatient() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer testServer = MockRestServiceServer.bindTo(builder).build();
        MetaWhatsAppProvider testProvider = new MetaWhatsAppProvider(builder,
                new ClinicPilotProperties.Meta("https://graph.example.test/", "v99.0", "100000000000001",
                        "synthetic-access-token", "synthetic-app-secret", "synthetic-verify-token", null,
                        "+91 00000 00777"),
                new ObjectMapper());
        testServer.expect(requestTo(URL))
                .andExpect(content().json("{\"to\": \"910000000777\", \"template\": {\"name\": \"appointment_reminder\"}}"))
                .andRespond(withSuccess("{\"messages\": [{\"id\": \"wamid.TEST\"}]}", MediaType.APPLICATION_JSON));

        SendResult result = testProvider.send(MESSAGE);

        assertThat(testProvider.isTestMode()).isTrue();
        assertThat(provider.isTestMode()).isFalse();
        assertThat(((Accepted) result).providerMessageId()).isEqualTo("wamid.TEST");
        testServer.verify();
    }

    @Test
    void aVeryLongAnswerIsShortenedForTheHistory() {
        String raw = MetaWhatsAppProvider.rawResponse(500, "x".repeat(5000).getBytes());
        assertThat(raw).hasSize(MetaWhatsAppProvider.MAX_RESPONSE_LENGTH).startsWith("HTTP 500 x");
    }

    @Test
    void aTemplateThatDoesNotExistIsAPermanentFailure() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\": {\"message\": \"(#132001) Template name does not exist in the translation\", "
                        + "\"code\": 132001}}"));

        Rejected rejected = (Rejected) provider.send(MESSAGE);

        assertThat(rejected.code()).isEqualTo("132001");
        assertThat(rejected.retryable()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(ints = {4, 190, 80007, 130429, 131016, 131048, 131056})
    void rateLimitsOutagesAndAnExpiredTokenAreRetried(int code) {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\": {\"message\": \"Synthetic error\", \"code\": " + code + "}}"));

        Rejected rejected = (Rejected) provider.send(MESSAGE);

        assertThat(rejected.code()).isEqualTo(String.valueOf(code));
        assertThat(rejected.retryable()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 502, 503})
    void serverErrorsAndHttp429AreRetriedEvenWithoutAnErrorBody(int httpStatus) {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.valueOf(httpStatus)));

        Rejected rejected = (Rejected) provider.send(MESSAGE);

        assertThat(rejected.code()).isEqualTo("HTTP_" + httpStatus);
        assertThat(rejected.retryable()).isTrue();
    }

    @Test
    void anErrorThatIsNotJsonIsStillReported() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.TEXT_HTML).body("<html>Bad Request</html>"));

        Rejected rejected = (Rejected) provider.send(MESSAGE);

        assertThat(rejected.code()).isEqualTo("HTTP_400");
        assertThat(rejected.retryable()).isFalse();
    }

    @Test
    void aSuccessWithoutAMessageIdIsNotTreatedAsSentAndNotRetried() {
        server.expect(requestTo(URL)).andRespond(withSuccess("{\"messaging_product\": \"whatsapp\"}",
                MediaType.APPLICATION_JSON));

        Rejected rejected = (Rejected) provider.send(MESSAGE);

        assertThat(rejected.code()).isEqualTo("NO_MESSAGE_ID");
        assertThat(rejected.retryable()).isFalse();
    }

    @Test
    void aConnectionThatWasNeverMadeIsRetried() {
        server.expect(requestTo(URL)).andRespond(request -> {
            throw new ConnectException("Connection refused");
        });

        Rejected rejected = (Rejected) provider.send(MESSAGE);

        assertThat(rejected.code()).isEqualTo("UNREACHABLE");
        assertThat(rejected.retryable()).isTrue();
    }

    @Test
    void aTimeoutWaitingForTheAnswerIsNotRetriedBecauseTheMessageMayHaveGoneOut() {
        server.expect(requestTo(URL)).andRespond(request -> {
            throw new SocketTimeoutException("Read timed out");
        });

        Rejected rejected = (Rejected) provider.send(MESSAGE);

        assertThat(rejected.code()).isEqualTo("NO_RESPONSE");
        assertThat(rejected.retryable()).isFalse();
    }

    @Test
    void theErrorTextNeverContainsTheAccessToken() throws IOException {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\": {\"message\": \"Error validating access token\", \"code\": 190}}"));

        Rejected rejected = (Rejected) provider.send(MESSAGE);

        assertThat(rejected.message()).doesNotContain("synthetic-access-token");
        assertThat(provider.name()).isEqualTo("META");
    }
}
