package com.clinicpilot.appointment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.clinicpilot.patient.Patient;
import com.clinicpilot.security.tenant.TenantOwnedEntity;
import com.clinicpilot.staff.StaffUser;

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
 * A visit: booked for a slot, or a walk-in. It is also the queue entry, since
 * {@code tokenNumber} is assigned when the patient checks in. Status changes
 * go through the methods below, which also stamp the matching time.
 */
@Entity
@Table(name = "appointments")
public class Appointment extends TenantOwnedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id", nullable = false, updatable = false)
    private Patient patient;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id", nullable = false, updatable = false)
    private StaffUser doctor;

    @Column(name = "appointment_date", nullable = false, updatable = false)
    private LocalDate appointmentDate;

    @Column(name = "slot_time", updatable = false)
    private LocalTime slotTime;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false)
    private AppointmentType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private AppointmentStatus status = AppointmentStatus.BOOKED;

    @Column(name = "token_number")
    private Integer tokenNumber;

    @Column(name = "reason")
    private String reason;

    @Column(name = "booked_by", updatable = false)
    private UUID bookedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "booking_source", nullable = false, updatable = false)
    private BookingSource bookingSource = BookingSource.RECEPTION;

    @Column(name = "checked_in_at")
    private Instant checkedInAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancel_reason")
    private String cancelReason;

    /** What the visit was charged, in INR. Null until billed; 0 for a free visit. */
    @Column(name = "billed_amount", precision = 10, scale = 2)
    private BigDecimal billedAmount;

    /** When the doctor asked the patient to come back; set on completion. */
    @Column(name = "follow_up_date")
    private LocalDate followUpDate;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Appointment() {
        // for JPA
    }

    public Appointment(Patient patient, StaffUser doctor, LocalDate appointmentDate, LocalTime slotTime,
                       AppointmentType type, String reason, UUID bookedBy, BookingSource bookingSource) {
        this.patient = patient;
        this.doctor = doctor;
        this.appointmentDate = appointmentDate;
        this.slotTime = slotTime;
        this.type = type;
        this.reason = reason;
        this.bookedBy = bookedBy;
        this.bookingSource = bookingSource;
    }

    /** Puts the patient in the queue with the given token. */
    public void checkIn(int token, Instant now) {
        this.status = AppointmentStatus.CHECKED_IN;
        this.tokenNumber = token;
        this.checkedInAt = now;
    }

    public void startConsultation(Instant now) {
        this.status = AppointmentStatus.IN_CONSULTATION;
        this.startedAt = now;
    }

    /** Also valid straight from the queue, for clinics that do not mark the start. */
    public void complete(Instant now, LocalDate followUpDate) {
        if (this.startedAt == null) {
            this.startedAt = now;
        }
        this.status = AppointmentStatus.COMPLETED;
        this.completedAt = now;
        this.followUpDate = followUpDate;
    }

    public void cancel(String reason, Instant now) {
        this.status = AppointmentStatus.CANCELLED;
        this.cancelledAt = now;
        this.cancelReason = reason;
    }

    public void markNoShow() {
        this.status = AppointmentStatus.NO_SHOW;
    }

    public Patient getPatient() {
        return patient;
    }

    public StaffUser getDoctor() {
        return doctor;
    }

    public LocalDate getAppointmentDate() {
        return appointmentDate;
    }

    public LocalTime getSlotTime() {
        return slotTime;
    }

    public AppointmentType getType() {
        return type;
    }

    public AppointmentStatus getStatus() {
        return status;
    }

    public Integer getTokenNumber() {
        return tokenNumber;
    }

    public String getReason() {
        return reason;
    }

    public BookingSource getBookingSource() {
        return bookingSource;
    }

    public Instant getCheckedInAt() {
        return checkedInAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    /** A doctor changed or withdrew the follow-up after the visit was completed. */
    public void changeFollowUp(LocalDate followUpDate) {
        this.followUpDate = followUpDate;
    }

    public LocalDate getFollowUpDate() {
        return followUpDate;
    }

    public BigDecimal getBilledAmount() {
        return billedAmount;
    }

    public void setBilledAmount(BigDecimal billedAmount) {
        this.billedAmount = billedAmount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public long getVersion() {
        return version;
    }
}
