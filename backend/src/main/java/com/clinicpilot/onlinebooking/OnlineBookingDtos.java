package com.clinicpilot.onlinebooking;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import com.clinicpilot.appointment.BookingSource;
import com.clinicpilot.patient.Gender;
import com.clinicpilot.staff.DoctorService.SessionDto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request and response shapes of online booking. The public ones never carry anything about a patient. */
public final class OnlineBookingDtos {

    private OnlineBookingDtos() {
    }

    // -- public ---------------------------------------------------------------

    public record PublicDoctor(UUID id, String fullName, String specialization) {
    }

    public record PublicBookingPage(String clinicName, String clinicPhone, List<PublicDoctor> doctors) {
    }

    /** A doctor's own public page. @param bookingToken the clinic's booking link */
    public record DoctorPage(UUID id, String fullName, String qualification, String speciality, String clinicName,
                             String clinicPhone, String address, String city, String state, String pincode,
                             List<SessionDto> hours, String bookingToken) {
    }

    /** A date with at least one free time. Taken times are not mentioned. */
    public record FreeDay(LocalDate date, List<LocalTime> times) {
    }

    public record OnlineBookingRequest(
            @NotBlank(message = "Name is required")
            @Size(max = 120, message = "Name must be at most 120 characters")
            String fullName,

            @NotBlank(message = "Mobile number is required")
            @Size(max = 20, message = "Enter a valid 10-digit Indian mobile number")
            String phone,

            @NotNull(message = "Gender is required")
            Gender gender,

            @NotNull(message = "Doctor is required")
            UUID doctorId,

            @NotNull(message = "Date is required")
            LocalDate date,

            @NotNull(message = "Time is required")
            LocalTime time,

            boolean whatsappOptIn,

            /** True when the visitor came from the QR code's page. */
            boolean fromQr,

            /** Hidden from people; only a program filling in every field sends it. */
            String leaveBlank) {
    }

    /** @param manageToken the secret of the patient's private link; shown once, never stored */
    public record Confirmation(String manageToken, BookingView booking) {
    }

    /** One booking as its private link shows it: the time and the doctor, and no name or number. */
    public record BookingView(String clinicName, String clinicPhone, UUID doctorId, String doctorName,
                              LocalDate date, LocalTime time, String status, boolean canRequestChange,
                              boolean canReschedule, ChangeView lastRequest, QueueView queue) {
    }

    /**
     * The patient's place in today's queue, from check-in until the visit
     * ends; numbers only, never who else is waiting.
     *
     * @param ahead     patients waiting with a lower token for the same doctor
     * @param nowSeeing the token with the doctor, or null when nobody is
     */
    public record QueueView(int token, int ahead, Integer nowSeeing) {
    }

    public record ChangeView(String type, LocalDate requestedDate, LocalTime requestedTime, String status) {
    }

    public record CancelBookingRequest(
            @Size(max = 300, message = "Note must be at most 300 characters")
            String note) {
    }

    public record RescheduleBookingRequest(
            @NotNull(message = "Date is required")
            LocalDate date,

            @NotNull(message = "Time is required")
            LocalTime time,

            @Size(max = 300, message = "Note must be at most 300 characters")
            String note) {
    }

    // -- staff ----------------------------------------------------------------

    /** Where one of the clinic's doctors has their page: /dr/{slug}. */
    public record DoctorPageLink(UUID doctorId, String fullName, String slug) {
    }

    /** @param listed the clinic's doctors appear on the public "Find a doctor" page while booking is on */
    public record BookingSettings(
            boolean enabled,

            @Min(value = 1, message = "Must be at least 1 day")
            @Max(value = 90, message = "Must be at most 90 days")
            int maxDaysAhead,

            @Min(value = 0, message = "Cannot be negative")
            @Max(value = 10080, message = "Must be at most 7 days")
            int minNoticeMinutes,

            boolean listed) {
    }

    /** @param bookedName what the person typed, when it is not the patient's name on file; otherwise null */
    public record OnlineBookingRow(UUID appointmentId, LocalDate date, LocalTime time, BookingSource source,
                                   UUID patientId, String patientCode, String patientName, String patientPhone,
                                   String bookedName, String doctorName, Instant bookedAt) {
    }

    public record ChangeRequestRow(UUID id, String type, UUID appointmentId, LocalDate date, LocalTime time,
                                   LocalDate requestedDate, LocalTime requestedTime, String note, UUID patientId,
                                   String patientName, String patientPhone, String doctorName, Instant createdAt) {
    }

    public record DeskView(List<OnlineBookingRow> bookings, List<ChangeRequestRow> requests) {
    }
}
