package com.clinicpilot.prescription;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import com.clinicpilot.patient.Patient;
import com.clinicpilot.security.tenant.TenantOwnedEntity;
import com.clinicpilot.staff.StaffUser;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * What a doctor prescribed at one visit. It starts as a draft that only its
 * author can change; signing makes it final. The database also refuses any
 * change to a signed prescription or its medicine lines (trigger in V1), so
 * that rule holds even if application code gets it wrong.
 */
@Entity
@Table(name = "prescriptions")
public class Prescription extends TenantOwnedEntity {

    public enum Status {
        DRAFT,
        /** Signed by the doctor. Stored as FINALIZED. */
        FINALIZED
    }

    @Column(name = "appointment_id", nullable = false, updatable = false)
    private UUID appointmentId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id", nullable = false, updatable = false)
    private Patient patient;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id", nullable = false, updatable = false)
    private StaffUser doctor;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "vitals")
    private Map<String, String> vitals;

    @Column(name = "complaints")
    private String complaints;

    @Column(name = "diagnosis")
    private String diagnosis;

    @Column(name = "advice")
    private String advice;

    @Column(name = "follow_up_date")
    private LocalDate followUpDate;

    @Column(name = "follow_up_instructions")
    private String followUpInstructions;

    /** How many days before the follow-up to remind the patient; 0 is the day itself. */
    @Column(name = "follow_up_reminder_days")
    private Integer followUpReminderDays;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.DRAFT;

    @Column(name = "finalized_at")
    private Instant finalizedAt;

    @OneToMany(mappedBy = "prescription", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder asc")
    private List<PrescriptionItem> items = new ArrayList<>();

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Prescription() {
        // for JPA
    }

    public Prescription(UUID appointmentId, Patient patient, StaffUser doctor) {
        this.appointmentId = appointmentId;
        this.patient = patient;
        this.doctor = doctor;
    }

    /** Replaces everything the doctor can edit. Only valid while a draft; the service checks. */
    public void replaceContent(Map<String, String> vitals, String complaints, String diagnosis, String advice,
                               LocalDate followUpDate, List<PrescriptionItem.Line> lines) {
        this.vitals = vitals == null || vitals.isEmpty() ? null : new LinkedHashMap<>(vitals);
        this.complaints = complaints;
        this.diagnosis = diagnosis;
        this.advice = advice;
        this.followUpDate = followUpDate;
        this.items.clear();
        int order = 0;
        for (PrescriptionItem.Line line : lines) {
            this.items.add(new PrescriptionItem(this, line, order++));
        }
    }

    /**
     * What goes with the follow-up date. Kept only while there is a date:
     * with no follow-up there is nothing to instruct or remind about.
     */
    public void setFollowUpDetails(String instructions, Integer reminderDays) {
        this.followUpInstructions = followUpDate == null ? null : instructions;
        this.followUpReminderDays = followUpDate == null ? null : reminderDays;
    }

    public void sign(Instant now) {
        this.status = Status.FINALIZED;
        this.finalizedAt = now;
    }

    public boolean isDraft() {
        return status == Status.DRAFT;
    }

    public UUID getAppointmentId() {
        return appointmentId;
    }

    public Patient getPatient() {
        return patient;
    }

    public StaffUser getDoctor() {
        return doctor;
    }

    public Map<String, String> getVitals() {
        return vitals == null ? Map.of() : vitals;
    }

    public String getComplaints() {
        return complaints;
    }

    public String getDiagnosis() {
        return diagnosis;
    }

    public String getAdvice() {
        return advice;
    }

    public LocalDate getFollowUpDate() {
        return followUpDate;
    }

    public String getFollowUpInstructions() {
        return followUpInstructions;
    }

    public Integer getFollowUpReminderDays() {
        return followUpReminderDays;
    }

    public Status getStatus() {
        return status;
    }

    public Instant getFinalizedAt() {
        return finalizedAt;
    }

    public List<PrescriptionItem> getItems() {
        return items;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}
