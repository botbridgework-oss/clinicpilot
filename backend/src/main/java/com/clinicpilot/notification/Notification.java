package com.clinicpilot.notification;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import com.clinicpilot.patient.Patient;
import com.clinicpilot.security.tenant.TenantOwnedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * One WhatsApp message to one patient: queued, then sent, then tracked to
 * delivery. The row is both the outbox entry and the history record.
 */
@Entity
@Table(name = "notifications")
public class Notification extends TenantOwnedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id", nullable = false, updatable = false)
    private Patient patient;

    @Column(name = "appointment_id", updatable = false)
    private UUID appointmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false)
    private NotificationType type;

    @Column(name = "channel", nullable = false, updatable = false)
    private String channel = "WHATSAPP";

    @Column(name = "recipient_phone", nullable = false)
    private String recipientPhone;

    @Column(name = "template_name", nullable = false, updatable = false)
    private String templateName;

    @Column(name = "template_language", nullable = false, updatable = false)
    private String templateLanguage;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "template_params", nullable = false, updatable = false)
    private List<String> templateParams;

    @Column(name = "scheduled_at", nullable = false)
    private Instant scheduledAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private NotificationStatus status = NotificationStatus.PENDING;

    @Column(name = "wa_message_id")
    private String waMessageId;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "read_at")
    private Instant readAt;

    @Column(name = "error_code")
    private String errorCode;

    @Column(name = "error_message")
    private String errorMessage;

    /** The provider's answer to the latest send attempt, as received. */
    @Column(name = "provider_response")
    private String providerResponse;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Notification() {
        // for JPA
    }

    public Notification(Patient patient, UUID appointmentId, NotificationType type,
                        MessageTemplates.Message message, Instant scheduledAt) {
        this.patient = patient;
        this.appointmentId = appointmentId;
        this.type = type;
        this.recipientPhone = patient.getPhone();
        this.templateName = message.templateName();
        this.templateLanguage = message.languageCode();
        this.templateParams = List.copyOf(message.params());
        this.scheduledAt = scheduledAt;
    }

    // -- outcomes of a send attempt -------------------------------------------

    public void markSent(String providerMessageId, Instant now) {
        this.status = NotificationStatus.SENT;
        this.waMessageId = providerMessageId;
        this.sentAt = now;
        this.errorCode = null;
        this.errorMessage = null;
    }

    public void retryLater(Instant nextAttemptAt, String code, String message) {
        this.status = NotificationStatus.PENDING;
        this.scheduledAt = nextAttemptAt;
        this.errorCode = code;
        this.errorMessage = message;
    }

    public void markFailed(String code, String message) {
        this.status = NotificationStatus.FAILED;
        this.errorCode = code;
        this.errorMessage = message;
    }

    public void cancel(String note) {
        this.status = NotificationStatus.CANCELLED;
        this.errorCode = null;
        this.errorMessage = note;
    }

    /** Keeps the provider's latest answer; an attempt with no answer leaves the previous one. */
    public void recordProviderResponse(String response) {
        if (response != null) {
            this.providerResponse = response;
        }
    }

    /** Staff asked for a failed message to be sent again: a fresh set of attempts, starting now. */
    public void requeue(Instant now) {
        this.status = NotificationStatus.PENDING;
        this.scheduledAt = now;
        this.attempts = 0;
        this.errorCode = null;
        this.errorMessage = null;
    }

    /** Keeps the number used for sending in step with the patient's current one. */
    public void setRecipientPhone(String recipientPhone) {
        this.recipientPhone = recipientPhone;
    }

    /**
     * Applies a delivery report from WhatsApp. Returns false when the report
     * changes nothing (late, repeated or out of order).
     */
    public boolean applyDeliveryReport(NotificationStatus reported, Instant at, String code, String message) {
        NotificationStatus next = status.afterDeliveryReport(reported).orElse(null);
        if (next == null) {
            return false;
        }
        this.status = next;
        switch (next) {
            case SENT -> this.sentAt = this.sentAt == null ? at : this.sentAt;
            case DELIVERED -> this.deliveredAt = at;
            case READ -> {
                this.readAt = at;
                if (this.deliveredAt == null) {
                    this.deliveredAt = at;
                }
            }
            case FAILED -> {
                this.errorCode = code;
                this.errorMessage = message;
            }
            default -> {
            }
        }
        return true;
    }

    public Patient getPatient() {
        return patient;
    }

    public UUID getAppointmentId() {
        return appointmentId;
    }

    public NotificationType getType() {
        return type;
    }

    public String getRecipientPhone() {
        return recipientPhone;
    }

    public String getTemplateName() {
        return templateName;
    }

    public String getTemplateLanguage() {
        return templateLanguage;
    }

    public List<String> getTemplateParams() {
        return templateParams;
    }

    public Instant getScheduledAt() {
        return scheduledAt;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public String getWaMessageId() {
        return waMessageId;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public Instant getReadAt() {
        return readAt;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getProviderResponse() {
        return providerResponse;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
