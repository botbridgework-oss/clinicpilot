package com.clinicpilot.signup;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Sends through Brevo's HTTPS API, which works on hosts that block SMTP. */
class BrevoMailer implements SignupMailer {

    static final String URL = "https://api.brevo.com/v3/smtp/email";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Logger log = LoggerFactory.getLogger(BrevoMailer.class);

    private final RestClient client;
    private final String url;
    private final SignupProperties settings;
    private final String apiKey;
    private final String senderEmail;

    BrevoMailer(RestClient.Builder builder, SignupProperties settings) {
        this(builder, settings, URL);
    }

    BrevoMailer(RestClient.Builder builder, SignupProperties settings, String url) {
        this.client = builder.build();
        this.url = url;
        this.settings = settings;
        this.apiKey = tidy(settings.brevoApiKey());
        this.senderEmail = tidy(settings.senderEmail());
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public void sendCode(String email, String code) {
        // Nothing the registering person typed goes in the text: anyone can
        // enter someone else's address, and must not get to write to them.
        send(email, "Your Clinisutra verification code",
                "Your Clinisutra verification code is " + code + ".\n\n"
                        + "It is valid for " + SignupService.CODE_MINUTES + " minutes. Do not share it with anyone.\n\n"
                        + "If you did not register a clinic, ignore this email.");
    }

    @Override
    public void sendPasswordCode(String email, String code) {
        send(email, "Your Clinisutra password reset code",
                "Your code to set a new Clinisutra password is " + code + ".\n\n"
                        + "It is valid for 10 minutes. Do not share it with anyone; we never ask for it.\n\n"
                        + "If you did not ask for this, ignore this email. Your password has not changed.");
    }

    private void send(String email, String subject, String text) {
        Map<String, Object> body = Map.of(
                "sender", Map.of("name", settings.senderName(), "email", senderEmail),
                "to", List.of(Map.of("email", email)),
                "subject", subject,
                "textContent", text);
        try {
            client.post().uri(url).header("api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON).body(json(body))
                    .retrieve().toBodilessEntity();
        } catch (RestClientResponseException e) {
            log.error("Brevo refused a verification email: HTTP {} {}", e.getStatusCode().value(), reason(e));
            throw new MailFailedException("refused");
        } catch (RestClientException e) {
            log.error("Brevo could not be reached: {}", e.getClass().getSimpleName());
            throw new MailFailedException("unreachable");
        }
    }

    /** As bytes, so the request states its length; an object would be streamed in chunks of unknown length. */
    private static byte[] json(Map<String, Object> body) {
        try {
            return JSON.writeValueAsBytes(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Brevo's explanation, without email addresses: they stay out of the log. */
    private static String reason(RestClientResponseException e) {
        String text = e.getResponseBodyAsString().replaceAll("[^\\s\"'<>]+@[^\\s\"'<>]+", "(address)")
                .replaceAll("\\s+", " ");
        return text.substring(0, Math.min(text.length(), 300));
    }

    /** Settings pasted into a hosting dashboard often bring spaces, a line break or quotes along. */
    private static String tidy(String value) {
        return value == null ? null : value.strip().replaceAll("^[\"']+|[\"']+$", "").strip();
    }
}
