package com.clinicpilot.notification.provider;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import com.clinicpilot.config.ClinicPilotProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Sends template messages through Meta's WhatsApp Cloud API:
 * {@code POST {base}/{version}/{phone-number-id}/messages}.
 *
 * <p>Only pre-approved templates are sent, never free text, because these are
 * messages the clinic starts. The access token is sent as a bearer header and
 * is never logged.
 */
public class MetaWhatsAppProvider implements WhatsAppProvider {

    private static final Logger log = LoggerFactory.getLogger(MetaWhatsAppProvider.class);

    /**
     * Error codes where the message certainly did not go out and a later
     * attempt may succeed: rate limits, temporary outages, and an expired
     * token (which an operator can replace while the retries run).
     */
    static final Set<Integer> RETRYABLE_CODES = Set.of(
            1, 2,           // unknown API error, service temporarily unavailable
            4,              // application rate limit
            190,            // access token expired or invalid
            80007,          // WhatsApp Business Account rate limit
            130429,         // throughput limit
            131000,         // something went wrong
            131016,         // service unavailable
            131048,         // spam rate limit
            131056);        // too many messages to this number in a short time

    private static final int MAX_ERROR_LENGTH = 500;
    /** How much of Meta's answer is kept in the message history. */
    static final int MAX_RESPONSE_LENGTH = 2000;

    private final RestClient client;
    private final ObjectMapper objectMapper;
    /** Test mode: the only number messages are sent to, in E.164; null when off. */
    private final String testRecipient;

    /**
     * @param builder a builder carrying the HTTP settings (timeouts); in tests
     *                it is bound to a mock server
     */
    public MetaWhatsAppProvider(RestClient.Builder builder, ClinicPilotProperties.Meta settings,
                                ObjectMapper objectMapper) {
        String base = settings.apiBaseUrl().replaceAll("/+$", "");
        this.client = builder
                .baseUrl(base + "/" + settings.apiVersion() + "/" + settings.phoneNumberId())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + settings.accessToken())
                .build();
        this.objectMapper = objectMapper;
        this.testRecipient = settings.testMode() ? Phones.toE164(settings.testRecipient()) : null;
    }

    @Override
    public String name() {
        return "META";
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public boolean isTestMode() {
        return testRecipient != null;
    }

    @Override
    public SendResult send(OutboundMessage original) {
        // Test mode: the patient's number is never contacted.
        OutboundMessage message = testRecipient == null ? original : new OutboundMessage(
                testRecipient, original.templateName(), original.languageCode(), original.bodyParams());
        try {
            return client.post()
                    .uri("/messages")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(requestBody(message))
                    .exchange((request, response) ->
                            interpret(response.getStatusCode().value(), response.getBody().readAllBytes()));
        } catch (ResourceAccessException e) {
            return connectionFailure(e);
        }
    }

    /** The JSON body of a template message, as the Cloud API defines it. */
    static Map<String, Object> requestBody(OutboundMessage message) {
        List<Map<String, String>> parameters = message.bodyParams().stream()
                .map(value -> Map.of("type", "text", "text", value))
                .toList();

        Map<String, Object> template = new LinkedHashMap<>();
        template.put("name", message.templateName());
        template.put("language", Map.of("code", message.languageCode()));
        if (!parameters.isEmpty()) {
            template.put("components", List.of(Map.of("type", "body", "parameters", parameters)));
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("messaging_product", "whatsapp");
        body.put("recipient_type", "individual");
        body.put("to", Phones.digitsOnly(message.toE164()));
        body.put("type", "template");
        body.put("template", template);
        return body;
    }

    private SendResult interpret(int httpStatus, byte[] responseBody) {
        String raw = rawResponse(httpStatus, responseBody);
        JsonNode json;
        try {
            json = responseBody.length == 0 ? objectMapper.createObjectNode() : objectMapper.readTree(responseBody);
        } catch (IOException e) {
            json = objectMapper.createObjectNode();
        }

        if (httpStatus >= 200 && httpStatus < 300) {
            String id = json.path("messages").path(0).path("id").asText("");
            if (id.isEmpty()) {
                // Accepted by HTTP but no id to track: do not resend blindly.
                return new Rejected("NO_MESSAGE_ID", "WhatsApp accepted the request but returned no message id", false,
                        raw);
            }
            return new Accepted(id, raw);
        }

        JsonNode error = json.path("error");
        int code = error.path("code").asInt(0);
        String detail = error.path("error_data").path("details").asText("");
        String text = error.path("message").asText("HTTP " + httpStatus);
        String message = truncate(detail.isEmpty() ? text : text + " (" + detail + ")");
        boolean retryable = httpStatus == 429 || httpStatus >= 500 || RETRYABLE_CODES.contains(code);
        // fbtrace_id is what Meta support asks for; it identifies the call, not the patient.
        log.warn("WhatsApp Cloud API rejected a message: http={} code={} retryable={} fbtrace_id={}",
                httpStatus, code, retryable, error.path("fbtrace_id").asText("-"));
        return new Rejected(code == 0 ? "HTTP_" + httpStatus : String.valueOf(code), message, retryable, raw);
    }

    /**
     * The request did not complete. If the connection was never made, nothing
     * was sent and it is safe to retry. Otherwise (for example a timeout
     * while waiting for the answer) the message may have gone out, so it is
     * not retried automatically.
     */
    private static SendResult connectionFailure(ResourceAccessException e) {
        Throwable cause = e.getMostSpecificCause();
        boolean neverConnected = cause instanceof ConnectException
                || cause instanceof UnknownHostException
                || cause instanceof NoRouteToHostException
                || cause instanceof HttpConnectTimeoutException;
        log.warn("WhatsApp Cloud API could not be reached: {} (never connected: {})",
                cause.getClass().getSimpleName(), neverConnected);
        return neverConnected
                ? new Rejected("UNREACHABLE", "WhatsApp could not be reached", true)
                : new Rejected("NO_RESPONSE", "No answer from WhatsApp; the outcome is unknown", false);
    }

    /**
     * Meta's answer for the history: the HTTP status and the body as received.
     * It holds the message id or the error, never the access token.
     */
    static String rawResponse(int httpStatus, byte[] body) {
        String text = new String(body, java.nio.charset.StandardCharsets.UTF_8).replaceAll("\\s+", " ").trim();
        String value = "HTTP " + httpStatus + (text.isEmpty() ? "" : " " + text);
        return value.length() <= MAX_RESPONSE_LENGTH ? value : value.substring(0, MAX_RESPONSE_LENGTH);
    }

    private static String truncate(String value) {
        return value.length() <= MAX_ERROR_LENGTH ? value : value.substring(0, MAX_ERROR_LENGTH);
    }
}
