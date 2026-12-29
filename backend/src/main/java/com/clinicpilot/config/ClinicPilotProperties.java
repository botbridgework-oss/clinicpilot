package com.clinicpilot.config;

import java.time.Duration;
import java.time.LocalTime;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "clinicpilot")
public record ClinicPilotProperties(Jwt jwt, Phone phone, Login login, WhatsApp whatsapp) {

    public record Jwt(String secret, Duration accessTokenTtl) {
    }

    public record Phone(boolean allowTestRange) {
    }

    public record Login(int maxFailedAttempts, Duration lockDuration) {
    }

    /**
     * @param provider         {@code disabled} (default), {@code mock} or {@code meta}
     * @param reminderLead     how long before the appointment the reminder goes out
     * @param followUpSendTime time of day, on the day before the follow-up date, the reminder goes out
     * @param maxAttempts      send attempts before a message is marked failed
     * @param batchSize        messages sent per clinic per scheduler run
     * @param interruptedAfter how long a message may sit mid-send before it is treated as interrupted
     */
    public record WhatsApp(String provider, Duration reminderLead, LocalTime followUpSendTime, int maxAttempts,
                           int batchSize, Duration interruptedAfter, Templates templates, Meta meta) {
    }

    /** Names of the templates approved in WhatsApp Manager, and their language code. */
    public record Templates(String confirmation, String reminder, String followUp, String treatmentCheck,
                            String language) {
    }

    /**
     * Credentials for the Meta WhatsApp Cloud API. All come from environment variables.
     *
     * @param businessAccountId optional WhatsApp Business Account id
     * @param testRecipient     optional; when set, every message goes to this number instead of the patient's
     */
    public record Meta(String apiBaseUrl, String apiVersion, String phoneNumberId, String accessToken,
                       String appSecret, String webhookVerifyToken, String businessAccountId,
                       String testRecipient) {

        public boolean testMode() {
            return testRecipient != null && !testRecipient.isBlank();
        }
    }
}
