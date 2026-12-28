package com.clinicpilot.notification;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.ConflictException;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.common.PageResponse;
import com.clinicpilot.notification.provider.WhatsAppProvider;
import com.clinicpilot.security.CurrentUser;

import jakarta.persistence.criteria.Predicate;

/** The message history staff see, and the manual retry of a failed message. */
@Service
public class NotificationService {

    public static final String NOT_FAILED = "NOT_FAILED";
    public static final String NO_CONSENT = "NO_CONSENT";
    public static final String WHATSAPP_DISABLED = "WHATSAPP_DISABLED";

    private static final int MAX_PAGE_SIZE = 100;

    private final NotificationRepository notifications;
    private final WhatsAppProvider provider;
    private final AuditLogger audit;
    private final Clock clock;

    public NotificationService(NotificationRepository notifications, WhatsAppProvider provider,
                               AuditLogger audit, Clock clock) {
        this.notifications = notifications;
        this.provider = provider;
        this.audit = audit;
        this.clock = clock;
    }

    /** Which provider is active. Never includes a credential. */
    public ProviderStatus providerStatus() {
        return new ProviderStatus(provider.name(), provider.isEnabled(), "MOCK".equals(provider.name()),
                provider.isTestMode());
    }

    /** Newest first. {@code status}, {@code type} and {@code patientId} narrow the list when given. */
    @Transactional(readOnly = true)
    public PageResponse<NotificationResponse> history(NotificationStatus status, NotificationType type,
                                                      UUID patientId, int page, int size) {
        Specification<Notification> spec = (root, query, cb) -> {
            if (!Long.class.equals(query.getResultType()) && !long.class.equals(query.getResultType())) {
                root.fetch("patient");
            }
            List<Predicate> all = new ArrayList<>();
            if (status != null) {
                all.add(cb.equal(root.get("status"), status));
            }
            if (type != null) {
                all.add(cb.equal(root.get("type"), type));
            }
            if (patientId != null) {
                all.add(cb.equal(root.get("patient").get("id"), patientId));
            }
            return cb.and(all.toArray(Predicate[]::new));
        };
        Page<Notification> result = notifications.findAll(spec, PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by(Sort.Order.desc("scheduledAt"), Sort.Order.asc("id"))));
        return PageResponse.of(result, NotificationResponse::from);
    }

    /**
     * Puts a failed message back in the queue with a fresh set of attempts.
     * Refused if the patient has since withdrawn consent.
     */
    @Transactional
    public NotificationResponse retry(UUID id, CurrentUser user) {
        if (!provider.isEnabled()) {
            throw new ConflictException(WHATSAPP_DISABLED, "WhatsApp is not configured, so nothing can be sent.");
        }
        Notification notification = notifications.findForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Message not found"));
        if (notification.getStatus() != NotificationStatus.FAILED) {
            throw new ConflictException(NOT_FAILED, "Only a failed message can be sent again.");
        }
        if (!notification.getPatient().isWhatsappOptIn()) {
            throw new ConflictException(NO_CONSENT, "The patient has not agreed to WhatsApp messages.");
        }
        String previousError = notification.getErrorCode();
        notification.requeue(clock.instant());
        notifications.saveAndFlush(notification);
        audit.record(user.userId(), "NOTIFICATION_RETRIED", "NOTIFICATION", notification.getId(),
                Map.of("status", "FAILED", "errorCode", previousError == null ? "" : previousError),
                Map.of("status", "PENDING"));
        return NotificationResponse.from(notification);
    }

    /** @param testMode true when every message goes to one test number instead of the patient */
    public record ProviderStatus(String provider, boolean enabled, boolean simulated, boolean testMode) {
    }

    public record PatientRef(UUID id, String patientCode, String fullName) {
    }

    /**
     * One row of the history. The message text itself lives in the approved
     * template; {@code params} are the values that filled it.
     */
    public record NotificationResponse(
            UUID id,
            NotificationType type,
            NotificationStatus status,
            PatientRef patient,
            String recipientPhone,
            UUID appointmentId,
            String templateName,
            List<String> params,
            Instant scheduledAt,
            int attempts,
            Instant lastAttemptAt,
            Instant sentAt,
            Instant deliveredAt,
            Instant readAt,
            String errorCode,
            String errorMessage,
            String providerMessageId,
            String providerResponse,
            Instant createdAt) {

        static NotificationResponse from(Notification n) {
            return new NotificationResponse(
                    n.getId(),
                    n.getType(),
                    n.getStatus(),
                    new PatientRef(n.getPatient().getId(), n.getPatient().getPatientCode(),
                            n.getPatient().getFullName()),
                    n.getRecipientPhone(),
                    n.getAppointmentId(),
                    n.getTemplateName(),
                    n.getTemplateParams(),
                    n.getScheduledAt(),
                    n.getAttempts(),
                    n.getLastAttemptAt(),
                    n.getSentAt(),
                    n.getDeliveredAt(),
                    n.getReadAt(),
                    n.getErrorCode(),
                    n.getErrorMessage(),
                    n.getWaMessageId(),
                    n.getProviderResponse(),
                    n.getCreatedAt());
        }
    }
}
