package com.clinicpilot.prescription;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request and response shapes of the prescription API. */
public final class PrescriptionDtos {

    private PrescriptionDtos() {
    }

    public record CreateRequest(@NotNull(message = "Appointment is required") UUID appointmentId) {
    }

    /** Vitals as the doctor noted them; free text, all optional. */
    public record Vitals(
            @Size(max = 30, message = "Blood pressure must be at most 30 characters") String bloodPressure,
            @Size(max = 30, message = "Pulse must be at most 30 characters") String pulse,
            @Size(max = 30, message = "Temperature must be at most 30 characters") String temperature,
            @Size(max = 30, message = "Weight must be at most 30 characters") String weight) {
    }

    public record ItemRequest(
            @NotBlank(message = "Medicine name is required")
            @Size(max = 200, message = "Medicine name must be at most 200 characters")
            String medicineName,
            @Size(max = 100, message = "Dosage must be at most 100 characters") String dosage,
            @Size(max = 100, message = "Frequency must be at most 100 characters") String frequency,
            @Size(max = 100, message = "Duration must be at most 100 characters") String duration,
            @Size(max = 300, message = "Instructions must be at most 300 characters") String instructions) {
    }

    /**
     * The whole editable content of a draft; saving replaces what was there.
     * A draft may be incomplete. {@code version} must be the one last read.
     */
    public record SaveRequest(
            @NotNull(message = "Version is required") Long version,
            @Valid Vitals vitals,
            @Size(max = 2000, message = "Complaints and notes must be at most 2000 characters") String complaints,
            @Size(max = 1000, message = "Diagnosis must be at most 1000 characters") String diagnosis,
            @Size(max = 2000, message = "Advice must be at most 2000 characters") String advice,
            LocalDate followUpDate,
            @Size(max = 500, message = "Follow-up instructions must be at most 500 characters")
            String followUpInstructions,
            @Min(value = 0, message = "Choose when to remind the patient")
            @Max(value = 2, message = "Choose when to remind the patient")
            Integer followUpReminderDays,
            @NotNull(message = "Medicines are required (the list may be empty)")
            @Size(max = PrescriptionRules.MAX_ITEMS, message = "A prescription can have at most 30 medicines")
            List<@Valid ItemRequest> items) {
    }

    public record SignRequest(@NotNull(message = "Version is required") Long version) {
    }

    public record ItemResponse(String medicineName, String dosage, String frequency, String duration,
                               String instructions) {
    }

    public record PatientRef(UUID id, String patientCode, String fullName, Integer ageYears, String gender) {
    }

    public record DoctorRef(UUID id, String fullName, String qualification, String registrationNo) {
    }

    /**
     * @param canEdit true only for the authoring doctor while it is a draft
     * @param signedAt null for a draft
     */
    public record PrescriptionResponse(
            UUID id,
            Prescription.Status status,
            UUID appointmentId,
            LocalDate visitDate,
            PatientRef patient,
            DoctorRef doctor,
            Vitals vitals,
            String complaints,
            String diagnosis,
            String advice,
            LocalDate followUpDate,
            String followUpInstructions,
            Integer followUpReminderDays,
            List<ItemResponse> items,
            Instant signedAt,
            Instant createdAt,
            Instant updatedAt,
            long version,
            boolean canEdit) {
    }

    /** One line of a patient's prescription history. */
    public record PrescriptionSummary(UUID id, Prescription.Status status, UUID appointmentId, LocalDate visitDate,
                                      String doctorName, String diagnosis, int medicineCount, Instant signedAt) {
    }

    /** What the prescription page needs to know about a visit that has no prescription yet. */
    public record VisitPrescription(UUID appointmentId, PrescriptionResponse prescription, boolean canCreate,
                                    String cannotCreateReason) {
    }
}
