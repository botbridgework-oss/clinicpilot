package com.clinicpilot.notification;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.clinicpilot.appointment.AppointmentStatus;

/**
 * What the dispatcher needs from storage. Kept as an interface so the sending
 * rules can be tested without a database; {@link JpaNotificationStore} is the
 * real implementation.
 */
public interface NotificationStore {

    /**
     * Takes up to {@code limit} messages that are due and marks them as being
     * sent, counting the attempt. A message is handed to exactly one caller:
     * two schedulers running at once never get the same message.
     */
    List<DueNotification> claimDue(Instant now, int limit);

    /** {@code providerResponse} is the provider's answer as received; it may be null. */
    void markSent(UUID id, String providerMessageId, Instant now, String providerResponse);

    /** Puts the message back in the queue for another attempt at {@code nextAttemptAt}. */
    void retryLater(UUID id, Instant nextAttemptAt, String errorCode, String errorMessage, String providerResponse);

    void markFailed(UUID id, String errorCode, String errorMessage, String providerResponse);

    /** The message is no longer wanted and will not be sent. */
    void cancel(UUID id, String note);

    /**
     * A claimed message with what is needed to decide whether it should still
     * go out.
     *
     * @param attempts          attempts made, including the one just claimed
     * @param recipientPhone    the patient's current number, E.164
     * @param patientOptedIn    the patient's consent as it stands now
     * @param appointmentStatus null when the message is not tied to an appointment
     * @param appointmentStart  null for walk-ins and for messages without an appointment
     */
    record DueNotification(
            UUID id,
            NotificationType type,
            int attempts,
            String recipientPhone,
            boolean patientOptedIn,
            String templateName,
            String languageCode,
            List<String> params,
            AppointmentStatus appointmentStatus,
            Instant appointmentStart) {
    }
}
