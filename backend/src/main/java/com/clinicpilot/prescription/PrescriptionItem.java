package com.clinicpilot.prescription;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.clinicpilot.security.tenant.TenantOwnedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One medicine line, exactly as the doctor typed it. Nothing is looked up or filled in. */
@Entity
@Table(name = "prescription_items")
public class PrescriptionItem extends TenantOwnedEntity {

    /** The doctor-entered content of a line. */
    public record Line(String medicineName, String dosage, String frequency, String duration, String instructions) {
    }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "prescription_id", nullable = false, updatable = false)
    private Prescription prescription;

    @Column(name = "medicine_name", nullable = false)
    private String medicineName;

    @Column(name = "dosage")
    private String dosage;

    @Column(name = "frequency")
    private String frequency;

    @Column(name = "duration")
    private String duration;

    @Column(name = "instructions")
    private String instructions;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PrescriptionItem() {
        // for JPA
    }

    PrescriptionItem(Prescription prescription, Line line, int sortOrder) {
        this.prescription = prescription;
        this.medicineName = line.medicineName();
        this.dosage = line.dosage();
        this.frequency = line.frequency();
        this.duration = line.duration();
        this.instructions = line.instructions();
        this.sortOrder = sortOrder;
    }

    public Line toLine() {
        return new Line(medicineName, dosage, frequency, duration, instructions);
    }

    public String getMedicineName() {
        return medicineName;
    }

    public String getDosage() {
        return dosage;
    }

    public String getFrequency() {
        return frequency;
    }

    public String getDuration() {
        return duration;
    }

    public String getInstructions() {
        return instructions;
    }
}
