package com.clinicpilot.signup;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Sends through Brevo's HTTPS API, which works on hosts that block SMTP. */
class BrevoMailer implements SignupMailer {

    static final String URL = "https://api.brevo.com/v3/smtp/email";

    private static final Logger log = LoggerFactory.getLogger(BrevoMailer.class);

    private final RestClient client;
    private final SignupProperties settings;

    BrevoMailer(RestClient.Builder builder, SignupProperties settings) {
        this.client = builder.build();
        this.settings = settings;
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public void sendCode(String email, String code) {
        // Nothing the registering person typed goes in the text: anyone can
        // enter someone else's address, and must not get to write to them.
        Map<String, Object> body = Map.of(
                "sender", Map.of("name", settings.senderName(), "email", settings.senderEmail()),
                "to", List.of(Map.of("email", email)),
                "subject", "Your Vaidyora verification code",
                "textContent", "Your Vaidyora verification code is " + code + ".\n\n"
                        + "It is valid for " + SignupService.CODE_MINUTES + " minutes. Do not share it with anyone.\n\n"
                        + "If you did not register a clinic, ignore this email.");
        try {
            client.post().uri(URL).header("api-key", settings.brevoApiKey())
                    .contentType(MediaType.APPLICATION_JSON).body(body)
                    .retrieve().toBodilessEntity();
        } catch (RestClientResponseException e) {
            // The address and the code stay out of the log.
            log.error("Brevo refused a verification email: HTTP {}", e.getStatusCode().value());
            throw new MailFailedException("refused");
        } catch (RestClientException e) {
            log.error("Brevo could not be reached: {}", e.getClass().getSimpleName());
            throw new MailFailedException("unreachable");
        }
    }
}
