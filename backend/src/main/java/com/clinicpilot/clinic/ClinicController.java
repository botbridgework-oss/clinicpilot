package com.clinicpilot.clinic;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.clinic.ClinicService.ClinicRequest;
import com.clinicpilot.clinic.ClinicService.ClinicResponse;
import com.clinicpilot.security.CurrentUser;

import jakarta.validation.Valid;

/** The signed-in clinic's profile. There is no clinic id in the path: it always comes from the token. */
@RestController
@RequestMapping("/api/v1/clinic")
@PreAuthorize("hasAnyRole('DOCTOR', 'RECEPTIONIST')")
public class ClinicController {

    private final ClinicService clinicService;

    public ClinicController(ClinicService clinicService) {
        this.clinicService = clinicService;
    }

    @GetMapping
    public ClinicResponse get() {
        return clinicService.get();
    }

    /** Clinic owner only. */
    @PutMapping
    @PreAuthorize("hasRole('DOCTOR')")
    public ClinicResponse update(@Valid @RequestBody ClinicRequest request, @AuthenticationPrincipal Jwt jwt) {
        return clinicService.update(request, CurrentUser.from(jwt));
    }
}
