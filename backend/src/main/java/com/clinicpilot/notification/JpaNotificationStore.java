package com.clinicpilot.notification;

import java.time.Instant;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.clinicpilot.appointment.Appointment;
import com.clinicpilot.appointment.AppointmentRepository;
import com.clinicpilot.config.ClockConfig;
import com.clinicpilot.security.tenant.TenantContext;

/**
 * The database-backed {@link NotificationStore}. Every method is its own
 * short transaction, so no transaction is held open while a message is on its
 * way to WhatsApp.
 */
@Component
public class JpaNotificationStore implements NotificationStore {

    private final NotificationRepository notifications;
    private final AppointmentRepository appointments;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public JpaNotificationStore(NotificationRepository notifications, AppointmentRepository appointments,
                                JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.notifications = notifications;
        this.appointments = appointments;
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Override
    public List<DueNotification> claimDue(Instant now, int limit) {
        List<DueNotification> claimed = transactions.execute(status -> {
            // One statement picks the due rows and marks them. SKIP LOCKED
            // makes a second scheduler pass over rows this one is taking, and
            // once the status is SENDING nobody picks them again.
            List<UUID> ids = jdbc.queryForList("""
                    update notifications
                    set status = 'SENDING', attempts = attempts + 1, last_attempt_at = ?
                    where id in (
                        select id from notifications
                        where clinic_id = ? and status = 'PENDING' and scheduled_at <= ?
                        order by scheduled_at
                        limit ?
                        for update skip locked)
                    returning id
                    """, UUID.class, Timestamp.from(now), TenantContext.require(), Timestamp.from(now), limit);
            if (ids.isEmpty()) {
                return List.<DueNotification>of();
            }

            List<Notification> rows = notifications.findWithPatientByIdIn(ids);
            List<UUID> appointmentIds = rows.stream().map(Notification::getAppointmentId)
                    .filter(java.util.Objects::nonNull).distinct().toList();
            Map<UUID, Appointment> appointmentsById = appointments.findAllById(appointmentIds).stream()
                    .collect(Collectors.toMap(Appointment::getId, Function.identity()));

            List<DueNotification> due = new ArrayList<>();
            for (Notification row : rows) {
                Appointment appointment = appointmentsById.get(row.getAppointmentId());
                // Send to the patient's number as it is now, not as it was when queued.
                row.setRecipientPhone(row.getPatient().getPhone());
                due.add(new DueNotification(
                        row.getId(),
                        row.getType(),
                        row.getAttempts(),
                        row.getPatient().getPhone(),
                        row.getPatient().isWhatsappOptIn(),
                        row.getTemplateName(),
                        row.getTemplateLanguage(),
                        row.getTemplateParams(),
                        appointment == null ? null : appointment.getStatus(),
                        startOf(appointment)));
            }
            return due;
        });
        return claimed == null ? List.of() : claimed;
    }

    private static Instant startOf(Appointment appointment) {
        if (appointment == null || appointment.getSlotTime() == null) {
            return null;
        }
        return appointment.getAppointmentDate().atTime(appointment.getSlotTime())
                .atZone(ClockConfig.CLINIC_ZONE).toInstant();
    }

    @Override
    public void markSent(UUID id, String providerMessageId, Instant now, String providerResponse) {
        update(id, row -> {
            row.markSent(providerMessageId, now);
            row.recordProviderResponse(providerResponse);
        });
    }

    @Override
    public void retryLater(UUID id, Instant nextAttemptAt, String errorCode, String errorMessage,
                           String providerResponse) {
        update(id, row -> {
            row.retryLater(nextAttemptAt, errorCode, errorMessage);
            row.recordProviderResponse(providerResponse);
        });
    }

    @Override
    public void markFailed(UUID id, String errorCode, String errorMessage, String providerResponse) {
        update(id, row -> {
            row.markFailed(errorCode, errorMessage);
            row.recordProviderResponse(providerResponse);
        });
    }

    @Override
    public void cancel(UUID id, String note) {
        update(id, row -> row.cancel(note));
    }

    private void update(UUID id, Consumer<Notification> change) {
        transactions.executeWithoutResult(status -> {
            Notification row = notifications.findForUpdate(id)
                    .orElseThrow(() -> new IllegalStateException("Notification " + id + " disappeared"));
            // A delivery report can overtake us; only a message still mid-send is ours to settle.
            if (row.getStatus() == NotificationStatus.SENDING) {
                change.accept(row);
                notifications.saveAndFlush(row);
            }
        });
    }
}
