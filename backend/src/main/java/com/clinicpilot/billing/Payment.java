package com.clinicpilot.billing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.clinicpilot.security.tenant.TenantOwnedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Money actually received for a visit. A payment is never edited or deleted:
 * a mistake is corrected by voiding it (with a reason) and recording a new
 * one. Voided payments stay on record but count for nothing.
 */
@Entity
@Table(name = "payments")
public class Payment extends TenantOwnedEntity {

    public enum Mode {
        CASH, UPI, CARD
    }

    @Column(name = "appointment_id", nullable = false, updatable = false)
    private UUID appointmentId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "amount", nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, updatable = false)
    private Mode mode;

    @Column(name = "reference_no", updatable = false)
    private String referenceNo;

    @Column(name = "paid_at", nullable = false, updatable = false)
    private Instant paidAt;

    @Column(name = "received_by", nullable = false, updatable = false)
    private UUID receivedBy;

    @Column(name = "voided_at")
    private Instant voidedAt;

    @Column(name = "voided_by")
    private UUID voidedBy;

    @Column(name = "void_reason")
    private String voidReason;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Payment() {
        // for JPA
    }

    public Payment(UUID appointmentId, UUID patientId, BigDecimal amount, Mode mode, String referenceNo,
                   Instant paidAt, UUID receivedBy) {
        this.appointmentId = appointmentId;
        this.patientId = patientId;
        this.amount = amount;
        this.mode = mode;
        this.referenceNo = referenceNo;
        this.paidAt = paidAt;
        this.receivedBy = receivedBy;
    }

    public void voidPayment(UUID by, String reason, Instant now) {
        this.voidedAt = now;
        this.voidedBy = by;
        this.voidReason = reason;
    }

    public boolean isVoided() {
        return voidedAt != null;
    }

    public UUID getAppointmentId() {
        return appointmentId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public Mode getMode() {
        return mode;
    }

    public String getReferenceNo() {
        return referenceNo;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    public Instant getVoidedAt() {
        return voidedAt;
    }

    public String getVoidReason() {
        return voidReason;
    }
}
