package com.clinicpilot.staff;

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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.staff.StaffService.ActiveRequest;
import com.clinicpilot.staff.StaffService.CreateStaffRequest;
import com.clinicpilot.staff.StaffService.PasswordRequest;
import com.clinicpilot.staff.StaffService.StaffResponse;

import jakarta.validation.Valid;

/** The clinic's staff logins. Clinic owner only; the service checks ownership. */
@RestController
@RequestMapping("/api/v1/staff")
@PreAuthorize("hasRole('DOCTOR')")
public class StaffController {

    private final StaffService staffService;

    public StaffController(StaffService staffService) {
        this.staffService = staffService;
    }

    @GetMapping
    public List<StaffResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return staffService.list(CurrentUser.from(jwt));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StaffResponse create(@Valid @RequestBody CreateStaffRequest request, @AuthenticationPrincipal Jwt jwt) {
        return staffService.create(request, CurrentUser.from(jwt));
    }

    @PutMapping("/{id}/active")
    public StaffResponse setActive(@PathVariable("id") UUID id, @Valid @RequestBody ActiveRequest request,
                                   @AuthenticationPrincipal Jwt jwt) {
        return staffService.setActive(id, request.active(), CurrentUser.from(jwt));
    }

    @PutMapping("/{id}/password")
    public StaffResponse resetPassword(@PathVariable("id") UUID id, @Valid @RequestBody PasswordRequest request,
                                       @AuthenticationPrincipal Jwt jwt) {
        return staffService.resetPassword(id, request.password(), CurrentUser.from(jwt));
    }
}
