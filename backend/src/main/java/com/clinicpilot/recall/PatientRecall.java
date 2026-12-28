package com.clinicpilot.recall;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.clinicpilot.security.tenant.TenantOwnedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * A doctor asked a patient to come back: when, with what instructions, and
 * how long before the date the patient should be reminded. There is at most
 * one per consultation (the database enforces it); a consultation that needs
 * no follow-up has none.
 */
@Entity
@Table(name = "patient_recalls")
public class PatientRecall extends TenantOwnedEntity {

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "doctor_id", nullable = false, updatable = false)
    private UUID doctorId;

    @Column(name = "appointment_id", nullable = false, updatable = false)
    private UUID appointmentId;

    @Column(name = "follow_up_date", nullable = false)
    private LocalDate followUpDate;

    @Column(name = "instructions")
    private String instructions;

    @Column(name = "reminder_days_before", nullable = false)
    private int reminderDaysBefore;

    /** Put aside by staff until this date; null when not snoozed. */
    @Column(name = "snoozed_until")
    private LocalDate snoozedUntil;

    /** Set when staff marked the recall completed by hand. */
    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "closed_by")
    private UUID closedBy;

    @Column(name = "closed_note")
    private String closedNote;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "updated_by", nullable = false)
    private UUID updatedBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PatientRecall() {
        // for JPA
    }

    public PatientRecall(UUID patientId, UUID doctorId, UUID appointmentId, LocalDate followUpDate,
                         String instructions, int reminderDaysBefore, UUID createdBy) {
        this.patientId = patientId;
        this.doctorId = doctorId;
        this.appointmentId = appointmentId;
        this.followUpDate = followUpDate;
        this.instructions = instructions;
        this.reminderDaysBefore = reminderDaysBefore;
        this.createdBy = createdBy;
        this.updatedBy = createdBy;
    }

    /** A new date starts the follow-up afresh: an earlier snooze or completion no longer applies. */
    public void change(LocalDate followUpDate, String instructions, int reminderDaysBefore, UUID changedBy) {
        if (!followUpDate.equals(this.followUpDate)) {
            reopen(changedBy);
        }
        this.followUpDate = followUpDate;
        this.instructions = instructions;
        this.reminderDaysBefore = reminderDaysBefore;
        this.updatedBy = changedBy;
    }

    public void snooze(LocalDate until, UUID changedBy) {
        this.snoozedUntil = until;
        this.updatedBy = changedBy;
    }

    public void close(Instant now, String note, UUID changedBy) {
        this.closedAt = now;
        this.closedBy = changedBy;
        this.closedNote = note;
        this.snoozedUntil = null;
        this.updatedBy = changedBy;
    }

    public void reopen(UUID changedBy) {
        this.closedAt = null;
        this.closedBy = null;
        this.closedNote = null;
        this.snoozedUntil = null;
        this.updatedBy = changedBy;
    }

    public LocalDate getSnoozedUntil() {
        return snoozedUntil;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public String getClosedNote() {
        return closedNote;
    }

    public UUID getPatientId() {
        return patientId;
    }

    public UUID getDoctorId() {
        return doctorId;
    }

    public UUID getAppointmentId() {
        return appointmentId;
    }

    public LocalDate getFollowUpDate() {
        return followUpDate;
    }

    public String getInstructions() {
        return instructions;
    }

    public int getReminderDaysBefore() {
        return reminderDaysBefore;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
