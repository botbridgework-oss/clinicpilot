package com.clinicpilot.recall;

import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.clinicpilot.config.ClinicPilotProperties;
import com.clinicpilot.config.ClockConfig;
import com.clinicpilot.notification.provider.WhatsAppProvider;
import com.clinicpilot.security.tenant.TenantContext;

/**
 * Automatic overdue detection. On a timer, moves each recall to the status
 * the calendar and the patient's appointments now call for: a follow-up date
 * that arrives becomes due today, one that passes becomes overdue, and a
 * patient who books or comes back is marked booked or completed.
 *
 * <p>Runs without a signed-in user, so it first asks the database which
 * clinics have a recall that is out of date and then works one clinic at a
 * time, under that clinic's isolation.
 *
 * <p>It then plans the WhatsApp reminders for those recalls (see
 * {@link RecallReminderService}). It never sends anything itself: reminders
 * go into the existing notification queue, and the notification job sends
 * them.
 */
@Component
public class RecallJobs {

    private static final Logger log = LoggerFactory.getLogger(RecallJobs.class);

    private final RecallStatusService statuses;
    private final RecallReminderService recallReminders;
    private final WhatsAppProvider provider;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ClinicPilotProperties.WhatsApp whatsapp;

    public RecallJobs(RecallStatusService statuses, RecallReminderService recallReminders,
                      WhatsAppProvider provider, JdbcTemplate jdbc, Clock clock,
                      ClinicPilotProperties properties) {
        this.statuses = statuses;
        this.recallReminders = recallReminders;
        this.provider = provider;
        this.jdbc = jdbc;
        this.clock = clock;
        this.whatsapp = properties.whatsapp();
    }

    @Scheduled(
            initialDelayString = "${clinicpilot.recalls.status-refresh-initial-delay:30s}",
            fixedDelayString = "${clinicpilot.recalls.status-refresh-interval:1m}")
    public void refreshStatusesOnSchedule() {
        try {
            refreshStatuses();
        } catch (RuntimeException e) {
            log.error("Recall status refresh failed; it will run again at the next interval", e);
        }
        // After the statuses, so a patient who has just booked is not reminded.
        try {
            syncReminders();
        } catch (RuntimeException e) {
            log.error("Recall reminder planning failed; it will run again at the next interval", e);
        }
    }

    /**
     * One pass of reminder planning over every clinic that has work: queues
     * the WhatsApp reminders that are missing and withdraws those no longer
     * needed. The existing notification job does the sending. Does nothing
     * while WhatsApp is disabled. Public so it can be run on demand in tests.
     */
    public RecallReminderService.Result syncReminders() {
        RecallReminderService.Result total = new RecallReminderService.Result(0, 0);
        if (!provider.isEnabled()) {
            return total;
        }
        List<UUID> clinicIds = jdbc.queryForList(
                "select recall_clinics_with_reminder_work(?, ?, ?)", UUID.class,
                Timestamp.from(clock.instant()), Time.valueOf(whatsapp.followUpSendTime()),
                ClockConfig.CLINIC_ZONE.getId());
        for (UUID clinicId : clinicIds) {
            try {
                total = total.plus(TenantContext.callAs(clinicId, recallReminders::syncClinic));
            } catch (RuntimeException e) {
                log.error("Recall reminder planning failed for clinic {}", clinicId, e);
            }
        }
        if (total.queued() > 0 || total.withdrawn() > 0) {
            log.info("Recall reminders: {} queued, {} withdrawn", total.queued(), total.withdrawn());
        }
        return total;
    }

    /** One pass over every clinic that has work. Public so it can be run on demand in tests. */
    public int refreshStatuses() {
        LocalDate today = LocalDate.now(clock);
        List<UUID> clinicIds = jdbc.queryForList(
                "select recall_clinics_with_stale_status(?)", UUID.class, Date.valueOf(today));
        int changed = 0;
        for (UUID clinicId : clinicIds) {
            try {
                changed += TenantContext.callAs(clinicId, statuses::refreshClinic);
            } catch (RuntimeException e) {
                // One clinic's problem must not hold up the others.
                log.error("Recall status refresh failed for clinic {}", clinicId, e);
            }
        }
        if (changed > 0) {
            log.info("Recall status refresh: {} recall(s) moved to a new status", changed);
        }
        return changed;
    }
}
