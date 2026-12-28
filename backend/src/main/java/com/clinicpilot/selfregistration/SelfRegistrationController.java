package com.clinicpilot.selfregistration;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.patient.PatientResponse;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.selfregistration.SelfRegistrationService.LinkResponse;
import com.clinicpilot.selfregistration.SelfRegistrationService.RequestResponse;

/** The staff side of QR self-registration: the clinic's link, and the requests waiting at the desk. */
@RestController
@RequestMapping("/api/v1/self-registration")
@PreAuthorize("hasAnyRole('DOCTOR', 'RECEPTIONIST')")
public class SelfRegistrationController {

    private final SelfRegistrationService service;

    public SelfRegistrationController(SelfRegistrationService service) {
        this.service = service;
    }

    @GetMapping("/link")
    public LinkResponse link() {
        return service.link();
    }

    /** Switches it on, or replaces the link. Clinic owner only. */
    @PostMapping("/link")
    @PreAuthorize("hasRole('DOCTOR')")
    public LinkResponse enable(@AuthenticationPrincipal Jwt jwt) {
        return service.enable(CurrentUser.from(jwt));
    }

    /** Switches it off. Clinic owner only. */
    @DeleteMapping("/link")
    @PreAuthorize("hasRole('DOCTOR')")
    public LinkResponse disable(@AuthenticationPrincipal Jwt jwt) {
        return service.disable(CurrentUser.from(jwt));
    }

    @GetMapping("/requests")
    public List<RequestResponse> pending() {
        return service.pending();
    }

    @PostMapping("/requests/{id}/confirm")
    @ResponseStatus(HttpStatus.CREATED)
    public PatientResponse confirm(@PathVariable("id") UUID id, @AuthenticationPrincipal Jwt jwt) {
        return service.confirm(id, CurrentUser.from(jwt));
    }

    @PostMapping("/requests/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@PathVariable("id") UUID id, @AuthenticationPrincipal Jwt jwt) {
        service.reject(id, CurrentUser.from(jwt));
    }
}
