package com.clinicpilot.notification;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.clinicpilot.config.ClinicPilotProperties;
import com.clinicpilot.notification.NotificationDispatcher.Summary;
import com.clinicpilot.notification.provider.MockWhatsAppProvider;
import com.clinicpilot.notification.provider.WhatsAppProvider;
import com.clinicpilot.security.tenant.TenantContext;

/**
 * The scheduled jobs behind WhatsApp messaging. They run without a signed-in
 * user, so each one first asks the database which clinics have work and then
 * does that work one clinic at a time, under that clinic's isolation.
 */
@Component
public class NotificationJobs {

    private static final Logger log = LoggerFactory.getLogger(NotificationJobs.class);

    /** How long the mock waits before reporting a message as delivered. */
    private static final Duration MOCK_DELIVERY_DELAY = Duration.ofSeconds(3);

    private final NotificationDispatcher dispatcher;
    private final DeliveryReportService deliveryReports;
    private final WhatsAppProvider provider;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Duration interruptedAfter;

    public NotificationJobs(NotificationDispatcher dispatcher, DeliveryReportService deliveryReports,
                            WhatsAppProvider provider, JdbcTemplate jdbc, Clock clock,
                            ClinicPilotProperties properties) {
        this.dispatcher = dispatcher;
        this.deliveryReports = deliveryReports;
        this.provider = provider;
        this.jdbc = jdbc;
        this.clock = clock;
        this.interruptedAfter = properties.whatsapp().interruptedAfter();
    }

    /** Sends every message that is due, in every clinic. */
    @Scheduled(
            initialDelayString = "${clinicpilot.whatsapp.poll-interval:60s}",
            fixedDelayString = "${clinicpilot.whatsapp.poll-interval:60s}")
    public void sendDueMessages() {
        if (!provider.isEnabled()) {
            return;
        }
        try {
            runOnce();
        } catch (RuntimeException e) {
            log.error("WhatsApp send job failed; it will run again at the next interval", e);
        }
    }

    /** One pass of the send job. Public so it can be run on demand in tests. */
    public Summary runOnce() {
        Instant now = clock.instant();

        int interrupted = closeInterrupted(now);
        if (interrupted > 0) {
            log.warn("{} WhatsApp message(s) were interrupted mid-send and marked failed", interrupted);
        }

        int sent = 0;
        int retrying = 0;
        int failed = 0;
        int cancelled = 0;
        List<UUID> clinicIds = jdbc.queryForList(
                "select notification_clinics_with_due(?)", UUID.class, Timestamp.from(now));
        for (UUID clinicId : clinicIds) {
            try {
                Summary summary = TenantContext.callAs(clinicId, dispatcher::dispatchDue);
                sent += summary.sent();
                retrying += summary.retrying();
                failed += summary.failed();
                cancelled += summary.cancelled();
            } catch (RuntimeException e) {
                // One clinic's problem must not hold up the others.
                log.error("WhatsApp send job failed for clinic {}", clinicId, e);
            }
        }
        Summary total = new Summary(sent, retrying, failed, cancelled);
        if (total.total() > 0) {
            log.info("WhatsApp send job: {} sent, {} to retry, {} failed, {} cancelled",
                    sent, retrying, failed, cancelled);
        }
        return total;
    }

    private int closeInterrupted(Instant now) {
        Integer closed = jdbc.queryForObject("select notification_fail_interrupted(?)", Integer.class,
                Timestamp.from(now.minus(interruptedAfter)));
        return closed == null ? 0 : closed;
    }

    /** Mock mode only: report accepted messages as delivered, as the real webhook would. */
    @Scheduled(initialDelay = 5_000, fixedDelay = 5_000)
    public void simulateMockDeliveries() {
        if (provider instanceof MockWhatsAppProvider mock) {
            deliverMockMessages(mock, Instant.now());
        }
    }

    int deliverMockMessages(MockWhatsAppProvider mock, Instant now) {
        int delivered = 0;
        for (String id : mock.takeDelivered(now, MOCK_DELIVERY_DELAY)) {
            try {
                if (deliveryReports.deliveryReport(id, NotificationStatus.DELIVERED, clock.instant(), null, null)) {
                    delivered++;
                }
            } catch (RuntimeException e) {
                log.error("Could not record a simulated delivery", e);
            }
        }
        return delivered;
    }
}
