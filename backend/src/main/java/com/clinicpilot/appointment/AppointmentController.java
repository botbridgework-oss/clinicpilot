package com.clinicpilot.appointment;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.appointment.AppointmentDtos.AppointmentResponse;
import com.clinicpilot.appointment.AppointmentDtos.BookAppointmentRequest;
import com.clinicpilot.appointment.AppointmentDtos.CancelRequest;
import com.clinicpilot.appointment.AppointmentDtos.CompleteRequest;
import com.clinicpilot.appointment.AppointmentDtos.SlotsResponse;
import com.clinicpilot.security.CurrentUser;

import jakarta.validation.Valid;

/**
 * Booking, the day's appointments and the queue. Doctors and receptionists
 * have the same access. The clinic always comes from the access token.
 */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAnyRole('DOCTOR', 'RECEPTIONIST')")
public class AppointmentController {

    private final AppointmentService appointmentService;

    public AppointmentController(AppointmentService appointmentService) {
        this.appointmentService = appointmentService;
    }

    @PostMapping("/appointments")
    public ResponseEntity<AppointmentResponse> book(@Valid @RequestBody BookAppointmentRequest request,
                                                    @AuthenticationPrincipal Jwt jwt) {
        AppointmentResponse booked = appointmentService.book(request, CurrentUser.from(jwt));
        return ResponseEntity.created(URI.create("/api/v1/appointments/" + booked.id())).body(booked);
    }

    /**
     * {@code date} is shorthand for one day; {@code from}/{@code to} give a
     * range of up to 31 days (for the calendar). With no dates, today.
     * {@code status} may be repeated or comma-separated.
     */
    @GetMapping("/appointments")
    public List<AppointmentResponse> list(
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "doctorId", required = false) UUID doctorId,
            @RequestParam(name = "status", required = false) Set<AppointmentStatus> status) {
        if (date != null) {
            return appointmentService.list(date, date, doctorId, status);
        }
        return appointmentService.list(from, to, doctorId, status);
    }

    @GetMapping("/appointments/{id}")
    public AppointmentResponse get(@PathVariable("id") UUID id) {
        return appointmentService.get(id);
    }

    @PostMapping("/appointments/{id}/check-in")
    public AppointmentResponse checkIn(@PathVariable("id") UUID id, @AuthenticationPrincipal Jwt jwt) {
        return appointmentService.checkIn(id, CurrentUser.from(jwt));
    }

    @PostMapping("/appointments/{id}/start")
    public AppointmentResponse start(@PathVariable("id") UUID id, @AuthenticationPrincipal Jwt jwt) {
        return appointmentService.start(id, CurrentUser.from(jwt));
    }

    @PostMapping("/appointments/{id}/complete")
    public AppointmentResponse complete(@PathVariable("id") UUID id,
                                        @Valid @RequestBody(required = false) CompleteRequest request,
                                        @AuthenticationPrincipal Jwt jwt) {
        return appointmentService.complete(id, request == null ? null : request.followUp(),
                CurrentUser.from(jwt));
    }

    @PostMapping("/appointments/{id}/cancel")
    public AppointmentResponse cancel(@PathVariable("id") UUID id,
                                      @Valid @RequestBody(required = false) CancelRequest request,
                                      @AuthenticationPrincipal Jwt jwt) {
        return appointmentService.cancel(id, request == null ? null : request.reason(), CurrentUser.from(jwt));
    }

    @PostMapping("/appointments/{id}/no-show")
    public AppointmentResponse markNoShow(@PathVariable("id") UUID id, @AuthenticationPrincipal Jwt jwt) {
        return appointmentService.markNoShow(id, CurrentUser.from(jwt));
    }

    /** The doctor's appointment times on a date, each marked free or not. */
    @GetMapping("/doctors/{doctorId}/slots")
    public SlotsResponse slots(
            @PathVariable("doctorId") UUID doctorId,
            @RequestParam(name = "date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return appointmentService.slots(doctorId, date);
    }
}
