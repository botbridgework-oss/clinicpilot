package com.clinicpilot.notification;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.clinicpilot.appointment.AppointmentStatus;
import com.clinicpilot.notification.NotificationStore.DueNotification;
import com.clinicpilot.notification.provider.WhatsAppProvider;
import com.clinicpilot.notification.provider.WhatsAppProvider.Accepted;
import com.clinicpilot.notification.provider.WhatsAppProvider.OutboundMessage;
import com.clinicpilot.notification.provider.WhatsAppProvider.Rejected;
import com.clinicpilot.notification.provider.WhatsAppProvider.SendResult;

/**
 * Sends the messages that are due for the current clinic. For each one:
 *
 * <ol>
 *   <li>check it should still go out (consent, and that the appointment is
 *       still upcoming); if not, cancel it;</li>
 *   <li>hand it to the provider;</li>
 *   <li>record the outcome: sent, try again later, or failed.</li>
 * </ol>
 *
 * A message is claimed before it is sent, so it is never sent twice, and one
 * message going wrong never stops the rest of the batch.
 */
public class NotificationDispatcher {

    static final String NO_CONSENT = "The patient has not agreed to WhatsApp messages";
    static final String NOT_UPCOMING = "The appointment is no longer upcoming";

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

    private final NotificationStore store;
    private final WhatsAppProvider provider;
    private final RetryPolicy retryPolicy;
    private final Clock clock;
    private final int batchSize;

    public NotificationDispatcher(NotificationStore store, WhatsAppProvider provider, RetryPolicy retryPolicy,
                                  Clock clock, int batchSize) {
        this.store = store;
        this.provider = provider;
        this.retryPolicy = retryPolicy;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    public record Summary(int sent, int retrying, int failed, int cancelled) {

        public int total() {
            return sent + retrying + failed + cancelled;
        }
    }

    public Summary dispatchDue() {
        if (!provider.isEnabled()) {
            return new Summary(0, 0, 0, 0);
        }
        int sent = 0;
        int retrying = 0;
        int failed = 0;
        int cancelled = 0;

        for (DueNotification due : store.claimDue(clock.instant(), batchSize)) {
            try {
                Optional<String> blocked = reasonNotToSend(due, clock.instant());
                if (blocked.isPresent()) {
                    store.cancel(due.id(), blocked.get());
                    cancelled++;
                    continue;
                }

                SendResult result = send(due);
                if (result instanceof Accepted accepted) {
                    store.markSent(due.id(), accepted.providerMessageId(), clock.instant(), accepted.rawResponse());
                    sent++;
                } else if (result instanceof Rejected rejected) {
                    Optional<Instant> next = rejected.retryable()
                            ? retryPolicy.nextAttempt(due.attempts(), clock.instant())
                            : Optional.empty();
                    if (next.isPresent()) {
                        store.retryLater(due.id(), next.get(), rejected.code(), rejected.message(),
                                rejected.rawResponse());
                        retrying++;
                    } else {
                        store.markFailed(due.id(), rejected.code(), rejected.message(), rejected.rawResponse());
                        failed++;
                    }
                    log.warn("WhatsApp message {} was not sent: code={} retry={}", due.id(), rejected.code(),
                            next.isPresent());
                }
            } catch (RuntimeException e) {
                // Recording the outcome failed. The message stays claimed and is
                // closed as "interrupted" later; it is not resent automatically.
                log.error("Could not finish WhatsApp message {}", due.id(), e);
            }
        }
        return new Summary(sent, retrying, failed, cancelled);
    }

    private SendResult send(DueNotification due) {
        try {
            return provider.send(new OutboundMessage(
                    due.recipientPhone(), due.templateName(), due.languageCode(), due.params()));
        } catch (RuntimeException e) {
            // A provider must not throw, but if one does the outcome is unknown.
            log.error("WhatsApp provider threw while sending message {}", due.id(), e);
            return new Rejected("PROVIDER_ERROR", "Unexpected error while sending; the outcome is unknown", false);
        }
    }

    /** Why a claimed message should not go out after all, if there is a reason. */
    static Optional<String> reasonNotToSend(DueNotification due, Instant now) {
        if (!due.patientOptedIn()) {
            return Optional.of(NO_CONSENT);
        }
        if (due.type().isAboutAnUpcomingAppointment()) {
            boolean stillBooked = due.appointmentStatus() == AppointmentStatus.BOOKED;
            boolean inTheFuture = due.appointmentStart() != null && due.appointmentStart().isAfter(now);
            if (!stillBooked || !inTheFuture) {
                return Optional.of(NOT_UPCOMING);
            }
        }
        return Optional.empty();
    }
}
