package com.clinicpilot.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import com.clinicpilot.appointment.AppointmentStatus;
import com.clinicpilot.notification.InMemoryNotificationStore.Row;
import com.clinicpilot.notification.NotificationDispatcher.Summary;
import com.clinicpilot.notification.provider.DisabledWhatsAppProvider;
import com.clinicpilot.notification.provider.MockWhatsAppProvider;
import com.clinicpilot.notification.provider.WhatsAppProvider;

/**
 * The sending workflow, run for real against the mock WhatsApp provider and
 * an in-memory store. No database, no network. Phone numbers are synthetic.
 */
class NotificationDispatcherMockModeTest {

    private static final Instant T0 = Instant.parse("2027-03-14T04:30:00Z");   // 10:00 in India

    private final InMemoryNotificationStore store = new InMemoryNotificationStore();
    private final MockWhatsAppProvider mock = new MockWhatsAppProvider();
    private final MutableClock clock = new MutableClock(T0);

    private NotificationDispatcher dispatcher(WhatsAppProvider provider) {
        return new NotificationDispatcher(store, provider, new RetryPolicy(4), clock, 20);
    }

    /** A reminder that is due now, for an appointment tomorrow. */
    private Row dueReminder() {
        Row row = new Row();
        row.scheduledAt = T0.minusSeconds(30);
        row.appointmentStart = T0.plus(Duration.ofHours(24));
        return store.add(row);
    }

    // -- sending -------------------------------------------------------------

    @Test
    void sendsADueMessageAndRecordsTheProviderId() {
        Row row = dueReminder();

        Summary summary = dispatcher(mock).dispatchDue();

        assertThat(summary).isEqualTo(new Summary(1, 0, 0, 0));
        assertThat(row.status).isEqualTo(NotificationStatus.SENT);
        assertThat(row.providerMessageId).startsWith("mock-");
        assertThat(row.sentAt).isEqualTo(T0);
        assertThat(row.attempts).isEqualTo(1);
        assertThat(row.errorCode).isNull();
    }

    @Test
    void keepsTheProvidersAnswerForSuccessesRetriesAndFailures() {
        Row accepted = dueReminder();
        dispatcher(new FixedProvider(new WhatsAppProvider.Accepted("wamid.X", "HTTP 200 {\"messages\":[{\"id\":\"wamid.X\"}]}")))
                .dispatchDue();
        assertThat(accepted.providerMessageId).isEqualTo("wamid.X");
        assertThat(accepted.providerResponse).isEqualTo("HTTP 200 {\"messages\":[{\"id\":\"wamid.X\"}]}");

        Row retried = dueReminder();
        dispatcher(new FixedProvider(new WhatsAppProvider.Rejected("130429", "Rate limit hit", true, "HTTP 429 rate"))).dispatchDue();
        assertThat(retried.status).isEqualTo(NotificationStatus.PENDING);
        assertThat(retried.providerResponse).isEqualTo("HTTP 429 rate");

        clock.set(T0);
        Row failed = dueReminder();
        retried.scheduledAt = T0.plus(Duration.ofDays(1));
        dispatcher(new FixedProvider(new WhatsAppProvider.Rejected("131026", "Undeliverable", false, "HTTP 400 no"))).dispatchDue();
        assertThat(failed.status).isEqualTo(NotificationStatus.FAILED);
        assertThat(failed.providerResponse).isEqualTo("HTTP 400 no");
    }

    @Test
    void doesNotSendBeforeTheScheduledTime() {
        Row row = dueReminder();
        row.scheduledAt = T0.plusSeconds(60);

        assertThat(dispatcher(mock).dispatchDue().total()).isZero();
        assertThat(row.status).isEqualTo(NotificationStatus.PENDING);

        clock.advance(Duration.ofSeconds(61));
        assertThat(dispatcher(mock).dispatchDue().sent()).isEqualTo(1);
    }

    @Test
    void sendsOldestFirstAndNoMoreThanTheBatchSize() {
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Row row = dueReminder();
            row.scheduledAt = T0.minusSeconds(100 - i);
            rows.add(row);
        }
        NotificationDispatcher small = new NotificationDispatcher(store, mock, new RetryPolicy(4), clock, 3);

        assertThat(small.dispatchDue().sent()).isEqualTo(3);
        assertThat(rows).extracting(row -> row.status).containsExactly(
                NotificationStatus.SENT, NotificationStatus.SENT, NotificationStatus.SENT,
                NotificationStatus.PENDING, NotificationStatus.PENDING);

        assertThat(small.dispatchDue().sent()).isEqualTo(2);
    }

    // -- no duplicates -------------------------------------------------------

    @Test
    void aMessageIsSentOnlyOnceHoweverOftenTheJobRuns() {
        Row row = dueReminder();
        NotificationDispatcher dispatcher = dispatcher(mock);

        assertThat(dispatcher.dispatchDue().sent()).isEqualTo(1);
        String firstId = row.providerMessageId;

        for (int run = 0; run < 5; run++) {
            clock.advance(Duration.ofMinutes(1));
            assertThat(dispatcher.dispatchDue().total()).isZero();
        }
        assertThat(row.providerMessageId).isEqualTo(firstId);
        assertThat(row.attempts).isEqualTo(1);
    }

    @Test
    void twoSchedulersRunningAtOnceNeverSendTheSameMessage() throws Exception {
        int messages = 40;
        for (int i = 0; i < messages; i++) {
            dueReminder();
        }
        CountingProvider counting = new CountingProvider();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Summary>> runs = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                runs.add(pool.submit(() -> {
                    go.await();
                    return new NotificationDispatcher(store, counting, new RetryPolicy(4), clock, 100).dispatchDue();
                }));
            }
            go.countDown();
            int sent = 0;
            for (Future<Summary> run : runs) {
                sent += run.get().sent();
            }
            assertThat(sent).isEqualTo(messages);
            assertThat(counting.sends()).isEqualTo(messages);
        } finally {
            pool.shutdownNow();
        }
    }

    // -- failed messages and retries -----------------------------------------

    @Test
    void aTemporaryFailureIsRetriedWithGrowingDelaysThenMarkedFailed() {
        Row row = dueReminder();
        row.phone = "+910000000998";   // the mock always answers "temporarily unavailable"
        NotificationDispatcher dispatcher = dispatcher(mock);

        // Attempt 1 fails: back in the queue, one minute later.
        assertThat(dispatcher.dispatchDue()).isEqualTo(new Summary(0, 1, 0, 0));
        assertThat(row.status).isEqualTo(NotificationStatus.PENDING);
        assertThat(row.scheduledAt).isEqualTo(T0.plus(Duration.ofMinutes(1)));
        assertThat(row.errorCode).isEqualTo("131016");

        // Not retried early.
        clock.advance(Duration.ofSeconds(30));
        assertThat(dispatcher.dispatchDue().total()).isZero();
        assertThat(row.attempts).isEqualTo(1);

        // Attempts 2 and 3: delays of 5 and 15 minutes.
        clock.set(row.scheduledAt);
        assertThat(dispatcher.dispatchDue().retrying()).isEqualTo(1);
        assertThat(row.scheduledAt).isEqualTo(clock.instant().plus(Duration.ofMinutes(5)));
        clock.set(row.scheduledAt);
        assertThat(dispatcher.dispatchDue().retrying()).isEqualTo(1);
        assertThat(row.scheduledAt).isEqualTo(clock.instant().plus(Duration.ofMinutes(15)));

        // Attempt 4 is the last: failed, and left alone afterwards.
        clock.set(row.scheduledAt);
        assertThat(dispatcher.dispatchDue()).isEqualTo(new Summary(0, 0, 1, 0));
        assertThat(row.status).isEqualTo(NotificationStatus.FAILED);
        assertThat(row.attempts).isEqualTo(4);
        assertThat(row.errorMessage).contains("temporarily unavailable");

        clock.advance(Duration.ofHours(2));
        assertThat(dispatcher.dispatchDue().total()).isZero();
        assertThat(row.attempts).isEqualTo(4);
    }

    @Test
    void aPermanentRejectionFailsAtOnceWithoutRetrying() {
        Row row = dueReminder();
        row.phone = "+910000000999";   // the mock answers "undeliverable"

        assertThat(dispatcher(mock).dispatchDue()).isEqualTo(new Summary(0, 0, 1, 0));

        assertThat(row.status).isEqualTo(NotificationStatus.FAILED);
        assertThat(row.attempts).isEqualTo(1);
        assertThat(row.errorCode).isEqualTo("131026");
        assertThat(row.providerMessageId).isNull();
    }

    @Test
    void aRetrySucceedsOnceTheProviderRecovers() {
        Row row = dueReminder();
        FlakyProvider flaky = new FlakyProvider(2);
        NotificationDispatcher dispatcher = dispatcher(flaky);

        assertThat(dispatcher.dispatchDue().retrying()).isEqualTo(1);
        clock.set(row.scheduledAt);
        assertThat(dispatcher.dispatchDue().retrying()).isEqualTo(1);
        clock.set(row.scheduledAt);
        assertThat(dispatcher.dispatchDue().sent()).isEqualTo(1);

        assertThat(row.status).isEqualTo(NotificationStatus.SENT);
        assertThat(row.attempts).isEqualTo(3);
        assertThat(row.errorCode).isNull();
        assertThat(row.providerMessageId).isEqualTo("flaky-3");
    }

    @Test
    void aProviderThatThrowsIsRecordedAsFailedNotRetried() {
        // The outcome is unknown, so resending could message the patient twice.
        Row row = dueReminder();
        WhatsAppProvider exploding = new CountingProvider() {
            @Override
            public SendResult send(OutboundMessage message) {
                throw new IllegalStateException("boom");
            }
        };

        assertThat(dispatcher(exploding).dispatchDue()).isEqualTo(new Summary(0, 0, 1, 0));
        assertThat(row.status).isEqualTo(NotificationStatus.FAILED);
        assertThat(row.errorCode).isEqualTo("PROVIDER_ERROR");
    }

    @Test
    void oneBadMessageDoesNotStopTheRestOfTheBatch() {
        Row bad = dueReminder();
        bad.phone = "+910000000999";
        bad.scheduledAt = T0.minusSeconds(120);
        Row good = dueReminder();

        assertThat(dispatcher(mock).dispatchDue()).isEqualTo(new Summary(1, 0, 1, 0));
        assertThat(bad.status).isEqualTo(NotificationStatus.FAILED);
        assertThat(good.status).isEqualTo(NotificationStatus.SENT);
    }

    // -- consent and relevance -----------------------------------------------

    @Test
    void nothingIsSentToAPatientWhoOptedOutAfterItWasQueued() {
        Row row = dueReminder();
        row.optedIn = false;
        CountingProvider counting = new CountingProvider();

        assertThat(dispatcher(counting).dispatchDue()).isEqualTo(new Summary(0, 0, 0, 1));

        assertThat(counting.sends()).isZero();
        assertThat(row.status).isEqualTo(NotificationStatus.CANCELLED);
        assertThat(row.errorMessage).isEqualTo(NotificationDispatcher.NO_CONSENT);
    }

    @Test
    void noReminderForAnAppointmentThatWasCancelledOrHasAlreadyStarted() {
        Row cancelled = dueReminder();
        cancelled.appointmentStatus = AppointmentStatus.CANCELLED;
        Row noShow = dueReminder();
        noShow.appointmentStatus = AppointmentStatus.NO_SHOW;
        Row arrived = dueReminder();
        arrived.appointmentStatus = AppointmentStatus.CHECKED_IN;
        Row past = dueReminder();
        past.appointmentStart = T0.minusSeconds(60);
        Row confirmation = dueReminder();
        confirmation.type = NotificationType.APPOINTMENT_CONFIRMATION;
        confirmation.appointmentStatus = AppointmentStatus.CANCELLED;
        CountingProvider counting = new CountingProvider();

        assertThat(dispatcher(counting).dispatchDue()).isEqualTo(new Summary(0, 0, 0, 5));

        assertThat(counting.sends()).isZero();
        assertThat(List.of(cancelled, noShow, arrived, past, confirmation))
                .allSatisfy(row -> {
                    assertThat(row.status).isEqualTo(NotificationStatus.CANCELLED);
                    assertThat(row.errorMessage).isEqualTo(NotificationDispatcher.NOT_UPCOMING);
                });
    }

    @Test
    void aFollowUpIsSentAfterTheVisitIsCompleted() {
        Row row = dueReminder();
        row.type = NotificationType.FOLLOW_UP;
        row.appointmentStatus = AppointmentStatus.COMPLETED;
        row.appointmentStart = T0.minus(Duration.ofDays(6));

        assertThat(dispatcher(mock).dispatchDue().sent()).isEqualTo(1);
        assertThat(row.status).isEqualTo(NotificationStatus.SENT);
    }

    @Test
    void nothingIsClaimedWhileWhatsAppIsDisabled() {
        Row row = dueReminder();

        assertThat(dispatcher(new DisabledWhatsAppProvider()).dispatchDue().total()).isZero();

        assertThat(row.status).isEqualTo(NotificationStatus.PENDING);
        assertThat(row.attempts).isZero();
    }

    // -- mock delivery reports -----------------------------------------------

    @Test
    void theMockReportsAcceptedMessagesAsDeliveredAfterADelayAndOnlyOnce() {
        Row row = dueReminder();
        dispatcher(mock).dispatchDue();
        Instant accepted = Instant.now();

        assertThat(mock.takeDelivered(accepted.minusSeconds(60), Duration.ofSeconds(3))).isEmpty();
        assertThat(mock.takeDelivered(accepted.plusSeconds(60), Duration.ofSeconds(3)))
                .containsExactly(row.providerMessageId);
        assertThat(mock.takeDelivered(accepted.plusSeconds(120), Duration.ofSeconds(3))).isEmpty();
    }

    // -- helpers -------------------------------------------------------------

    /** Accepts everything and counts how many sends it saw. */
    private static class CountingProvider implements WhatsAppProvider {
        private final java.util.concurrent.atomic.AtomicInteger sends = new java.util.concurrent.atomic.AtomicInteger();

        int sends() {
            return sends.get();
        }

        @Override
        public String name() {
            return "TEST";
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public SendResult send(OutboundMessage message) {
            return new Accepted("test-" + sends.incrementAndGet());
        }
    }

    /** Answers every send with the same result. */
    private static final class FixedProvider extends CountingProvider {
        private final SendResult result;

        FixedProvider(SendResult result) {
            this.result = result;
        }

        @Override
        public SendResult send(OutboundMessage message) {
            return result;
        }
    }

    /** Fails with a retryable error a set number of times, then accepts. */
    private static final class FlakyProvider extends CountingProvider {
        private int failuresLeft;
        private int calls;

        FlakyProvider(int failures) {
            this.failuresLeft = failures;
        }

        @Override
        public SendResult send(OutboundMessage message) {
            calls++;
            if (failuresLeft-- > 0) {
                return new Rejected("130429", "Rate limit hit", true);
            }
            return new Accepted("flaky-" + calls);
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        void set(Instant instant) {
            now = instant;
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("Asia/Kolkata");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
