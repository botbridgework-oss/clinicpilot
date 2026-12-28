package com.clinicpilot.onlinebooking;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.onlinebooking.OnlineBookingDtos.BookingSettings;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.DeskView;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.DoctorPageLink;
import com.clinicpilot.security.CurrentUser;

import jakarta.validation.Valid;

/** The staff side of online booking: the settings, and what is waiting at the front desk. */
@RestController
@RequestMapping("/api/v1/online-booking")
@PreAuthorize("hasAnyRole('DOCTOR', 'RECEPTIONIST')")
public class OnlineBookingController {

    private final OnlineBookingDeskService service;

    public OnlineBookingController(OnlineBookingDeskService service) {
        this.service = service;
    }

    @GetMapping("/settings")
    public BookingSettings settings() {
        return service.settings();
    }

    /** Clinic owner only. */
    @PutMapping("/settings")
    @PreAuthorize("hasRole('DOCTOR')")
    public BookingSettings change(@Valid @RequestBody BookingSettings settings, @AuthenticationPrincipal Jwt jwt) {
        return service.change(settings, CurrentUser.from(jwt));
    }

    @GetMapping("/doctor-pages")
    public List<DoctorPageLink> doctorPages() {
        return service.doctorPages();
    }

    /** Upcoming online bookings, newest first, and the change requests waiting for an answer. */
    @GetMapping("/desk")
    public DeskView desk(@RequestParam(name = "doctorId", required = false) UUID doctorId) {
        return service.desk(doctorId);
    }

    @PostMapping("/requests/{id}/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void accept(@PathVariable("id") UUID id, @AuthenticationPrincipal Jwt jwt) {
        service.accept(id, CurrentUser.from(jwt));
    }

    @PostMapping("/requests/{id}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decline(@PathVariable("id") UUID id, @AuthenticationPrincipal Jwt jwt) {
        service.decline(id, CurrentUser.from(jwt));
    }
}
