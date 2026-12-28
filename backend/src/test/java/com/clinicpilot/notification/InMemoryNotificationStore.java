package com.clinicpilot.notification;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.clinicpilot.appointment.AppointmentStatus;

/**
 * A {@link NotificationStore} held in memory, following the same rules as the
 * database one: only PENDING messages whose time has come are claimed, a
 * claim marks the message SENDING and counts the attempt.
 */
class InMemoryNotificationStore implements NotificationStore {

    static final class Row {
        final UUID id = UUID.randomUUID();
        NotificationType type = NotificationType.APPOINTMENT_REMINDER;
        NotificationStatus status = NotificationStatus.PENDING;
        Instant scheduledAt;
        int attempts;
        String phone = "+910000000111";
        boolean optedIn = true;
        AppointmentStatus appointmentStatus = AppointmentStatus.BOOKED;
        Instant appointmentStart;
        String providerMessageId;
        Instant sentAt;
        String errorCode;
        String errorMessage;
        String providerResponse;
    }

    private final Map<UUID, Row> rows = new LinkedHashMap<>();

    Row add(Row row) {
        rows.put(row.id, row);
        return row;
    }

    @Override
    public synchronized List<DueNotification> claimDue(Instant now, int limit) {
        List<DueNotification> claimed = new ArrayList<>();
        rows.values().stream()
                .filter(row -> row.status == NotificationStatus.PENDING && !row.scheduledAt.isAfter(now))
                .sorted(Comparator.comparing(row -> row.scheduledAt))
                .limit(limit)
                .forEach(row -> {
                    row.status = NotificationStatus.SENDING;
                    row.attempts++;
                    claimed.add(new DueNotification(row.id, row.type, row.attempts, row.phone, row.optedIn,
                            "appointment_reminder", "en",
                            List.of("Asha Synthetic", "Synthetic Clinic A", "Mon, 15 Mar 2027", "10:15 AM"),
                            row.appointmentStatus, row.appointmentStart));
                });
        return claimed;
    }

    @Override
    public void markSent(UUID id, String providerMessageId, Instant now, String providerResponse) {
        Row row = rows.get(id);
        row.providerResponse = providerResponse;
        row.status = NotificationStatus.SENT;
        row.providerMessageId = providerMessageId;
        row.sentAt = now;
        row.errorCode = null;
        row.errorMessage = null;
    }

    @Override
    public void retryLater(UUID id, Instant nextAttemptAt, String errorCode, String errorMessage,
                           String providerResponse) {
        Row row = rows.get(id);
        row.providerResponse = providerResponse;
        row.status = NotificationStatus.PENDING;
        row.scheduledAt = nextAttemptAt;
        row.errorCode = errorCode;
        row.errorMessage = errorMessage;
    }

    @Override
    public void markFailed(UUID id, String errorCode, String errorMessage, String providerResponse) {
        Row row = rows.get(id);
        row.providerResponse = providerResponse;
        row.status = NotificationStatus.FAILED;
        row.errorCode = errorCode;
        row.errorMessage = errorMessage;
    }

    @Override
    public void cancel(UUID id, String note) {
        Row row = rows.get(id);
        row.status = NotificationStatus.CANCELLED;
        row.errorMessage = note;
    }
}
