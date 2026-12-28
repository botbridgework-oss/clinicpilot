package com.clinicpilot.appointment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import com.clinicpilot.recall.RecallDtos.FollowUpDetails;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request and response shapes of the appointment API. */
public final class AppointmentDtos {

    private AppointmentDtos() {
    }

    /**
     * Books an appointment. For {@code SCHEDULED}, {@code appointmentDate} and
     * {@code slotTime} are required. For {@code WALK_IN} both are ignored:
     * the visit is for today and the patient is checked in at once.
     */
    public record BookAppointmentRequest(
            @NotNull(message = "Patient is required")
            UUID patientId,

            @NotNull(message = "Doctor is required")
            UUID doctorId,

            @NotNull(message = "Appointment type is required")
            AppointmentType type,

            LocalDate appointmentDate,

            LocalTime slotTime,

            @Size(max = 500, message = "Reason must be at most 500 characters")
            String reason) {
    }

    public record CancelRequest(
            @Size(max = 500, message = "Reason must be at most 500 characters")
            String reason) {
    }

    /** Optional body when completing a visit. */
    public record CompleteRequest(
            LocalDate followUpDate,
            @Size(max = 500, message = "Follow-up instructions must be at most 500 characters")
            String followUpInstructions,
            @Min(value = 0, message = "Choose when to remind the patient")
            @Max(value = 2, message = "Choose when to remind the patient")
            Integer reminderDaysBefore) {

        FollowUpDetails followUp() {
            return new FollowUpDetails(followUpDate, followUpInstructions, reminderDaysBefore);
        }
    }

    public record PatientSummary(UUID id, String patientCode, String fullName, String phone) {
    }

    public record DoctorSummary(UUID id, String fullName) {
    }

    public record AppointmentResponse(
            UUID id,
            LocalDate appointmentDate,
            LocalTime slotTime,
            AppointmentType type,
            AppointmentStatus status,
            BookingSource source,
            Integer tokenNumber,
            String reason,
            String cancelReason,
            LocalDate followUpDate,
            BigDecimal billedAmount,
            PatientSummary patient,
            DoctorSummary doctor,
            Instant checkedInAt,
            Instant startedAt,
            Instant completedAt,
            Instant cancelledAt,
            Instant createdAt,
            long version) {

        static AppointmentResponse from(Appointment a) {
            return new AppointmentResponse(
                    a.getId(),
                    a.getAppointmentDate(),
                    a.getSlotTime(),
                    a.getType(),
                    a.getStatus(),
                    a.getBookingSource(),
                    a.getTokenNumber(),
                    a.getReason(),
                    a.getCancelReason(),
                    a.getFollowUpDate(),
                    a.getBilledAmount(),
                    new PatientSummary(a.getPatient().getId(), a.getPatient().getPatientCode(),
                            a.getPatient().getFullName(), a.getPatient().getPhone()),
                    new DoctorSummary(a.getDoctor().getId(), a.getDoctor().getFullName()),
                    a.getCheckedInAt(),
                    a.getStartedAt(),
                    a.getCompletedAt(),
                    a.getCancelledAt(),
                    a.getCreatedAt(),
                    a.getVersion());
        }
    }

    /** One bookable start time. {@code available} is false when it is taken or already past. */
    public record Slot(LocalTime time, boolean available) {
    }

    /** {@code working} is false when the doctor has no session on that weekday. */
    public record SlotsResponse(UUID doctorId, LocalDate date, boolean working, List<Slot> slots) {
    }
}
