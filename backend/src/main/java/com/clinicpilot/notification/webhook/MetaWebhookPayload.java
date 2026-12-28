package com.clinicpilot.notification.webhook;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.clinicpilot.notification.NotificationStatus;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Picks out of a WhatsApp webhook call the two things ClinicPilot acts on:
 * delivery reports for messages it sent, and text replies from patients.
 * Everything else in the payload is ignored. Pure parsing, no side effects.
 *
 * <p>Shape: {@code entry[].changes[].value.statuses[]} and
 * {@code entry[].changes[].value.messages[]}.
 */
public final class MetaWebhookPayload {

    private MetaWebhookPayload() {
    }

    /** A status update for a message we sent. {@code errorCode} is set only for failures. */
    public record DeliveryReport(String messageId, NotificationStatus status, Instant at, String errorCode,
                                 String errorMessage) {
    }

    /** A text (or quick-reply button) message from a patient. {@code from} is digits with country code. */
    public record InboundText(String from, String text) {
    }

    public record Parsed(List<DeliveryReport> reports, List<InboundText> replies) {
    }

    public static Parsed parse(JsonNode root) {
        return parse(root, null);
    }

    /**
     * @param businessAccountId when given, entries about any other WhatsApp
     *                          Business Account are skipped
     */
    public static Parsed parse(JsonNode root, String businessAccountId) {
        List<DeliveryReport> reports = new ArrayList<>();
        List<InboundText> replies = new ArrayList<>();
        if (!"whatsapp_business_account".equals(root.path("object").asText())) {
            return new Parsed(reports, replies);
        }
        boolean anyAccount = businessAccountId == null || businessAccountId.isBlank();
        for (JsonNode entry : root.path("entry")) {
            if (!anyAccount && !businessAccountId.trim().equals(entry.path("id").asText(""))) {
                continue;
            }
            for (JsonNode change : entry.path("changes")) {
                JsonNode value = change.path("value");
                for (JsonNode status : value.path("statuses")) {
                    DeliveryReport report = toReport(status);
                    if (report != null) {
                        reports.add(report);
                    }
                }
                for (JsonNode message : value.path("messages")) {
                    InboundText reply = toReply(message);
                    if (reply != null) {
                        replies.add(reply);
                    }
                }
            }
        }
        return new Parsed(reports, replies);
    }

    private static DeliveryReport toReport(JsonNode status) {
        String id = status.path("id").asText("");
        NotificationStatus mapped = switch (status.path("status").asText("")) {
            case "sent" -> NotificationStatus.SENT;
            case "delivered" -> NotificationStatus.DELIVERED;
            case "read" -> NotificationStatus.READ;
            case "failed" -> NotificationStatus.FAILED;
            default -> null;
        };
        if (id.isEmpty() || mapped == null) {
            return null;
        }
        long epochSeconds = status.path("timestamp").asLong(0);
        Instant at = epochSeconds > 0 ? Instant.ofEpochSecond(epochSeconds) : Instant.now();

        String errorCode = null;
        String errorMessage = null;
        if (mapped == NotificationStatus.FAILED) {
            JsonNode error = status.path("errors").path(0);
            errorCode = error.path("code").asText("UNKNOWN");
            String title = error.path("title").asText(error.path("message").asText("Delivery failed"));
            String details = error.path("error_data").path("details").asText("");
            errorMessage = details.isEmpty() ? title : title + " (" + details + ")";
        }
        return new DeliveryReport(id, mapped, at, errorCode, errorMessage);
    }

    private static InboundText toReply(JsonNode message) {
        String from = message.path("from").asText("");
        String text = switch (message.path("type").asText("")) {
            case "text" -> message.path("text").path("body").asText("");
            case "button" -> message.path("button").path("text").asText("");
            default -> "";
        };
        return from.isEmpty() || text.isEmpty() ? null : new InboundText(from, text);
    }
}
