package com.clinicpilot.notification;

import java.util.Optional;

/**
 * <pre>
 * PENDING ──claimed──▶ SENDING ──accepted──▶ SENT ──▶ DELIVERED ──▶ READ
 *    ▲                    │                    └──▶ FAILED (reported later by WhatsApp)
 *    └──retry later───────┤
 *                         └──rejected for good, or attempts used up──▶ FAILED
 * PENDING ──▶ CANCELLED (opted out, appointment cancelled, or no longer relevant)
 * </pre>
 */
public enum NotificationStatus {
    /** Waiting for its scheduled time, or for the next retry. */
    PENDING,
    /** Claimed by the scheduler; the request to WhatsApp is in flight. */
    SENDING,
    /** Accepted by WhatsApp. */
    SENT,
    DELIVERED,
    READ,
    FAILED,
    CANCELLED;

    /**
     * The status after a delivery report from WhatsApp, or empty if the report
     * changes nothing. Reports can arrive late or out of order, so a message
     * only ever moves forward: a "sent" report never undoes "delivered".
     */
    public Optional<NotificationStatus> afterDeliveryReport(NotificationStatus reported) {
        boolean inFlight = this == SENDING || this == SENT;
        return switch (reported) {
            case SENT -> this == SENDING ? Optional.of(SENT) : Optional.empty();
            case DELIVERED -> inFlight ? Optional.of(DELIVERED) : Optional.empty();
            case READ -> inFlight || this == DELIVERED ? Optional.of(READ) : Optional.empty();
            case FAILED -> inFlight ? Optional.of(FAILED) : Optional.empty();
            default -> Optional.empty();
        };
    }
}
