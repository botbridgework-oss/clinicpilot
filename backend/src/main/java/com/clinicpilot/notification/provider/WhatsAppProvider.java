package com.clinicpilot.notification.provider;

import java.util.List;

/**
 * Sends one approved template message. There are three implementations,
 * chosen by {@code clinicpilot.whatsapp.provider}: disabled, mock (local
 * demos) and Meta's WhatsApp Cloud API.
 */
public interface WhatsAppProvider {

    /** {@code DISABLED}, {@code MOCK} or {@code META}; shown to staff, never a credential. */
    String name();

    /** False when messages should not even be queued. */
    boolean isEnabled();

    SendResult send(OutboundMessage message);

    /** True when every message is redirected to one test number instead of the patient. */
    default boolean isTestMode() {
        return false;
    }

    /**
     * @param toE164       recipient, e.g. {@code +919812345678}
     * @param templateName a template approved in WhatsApp Manager
     * @param bodyParams   values for the template body's {{1}}, {{2}}, ... in order
     */
    record OutboundMessage(String toE164, String templateName, String languageCode, List<String> bodyParams) {
    }

    sealed interface SendResult permits Accepted, Rejected {
    }

    /**
     * WhatsApp took the message. Delivery is reported later through the webhook.
     *
     * @param rawResponse the provider's answer as received, kept for the history; may be null
     */
    record Accepted(String providerMessageId, String rawResponse) implements SendResult {

        public Accepted(String providerMessageId) {
            this(providerMessageId, null);
        }
    }

    /**
     * The message was not accepted.
     *
     * @param retryable true only when trying again later may work AND the
     *                  message certainly did not go out (rate limits, outages,
     *                  connection refused). An unknown outcome is not
     *                  retryable, because retrying could message the patient
     *                  twice.
     * @param rawResponse the provider's answer as received, kept for the history; may be null
     */
    record Rejected(String code, String message, boolean retryable, String rawResponse) implements SendResult {

        public Rejected(String code, String message, boolean retryable) {
            this(code, message, retryable, null);
        }
    }
}
