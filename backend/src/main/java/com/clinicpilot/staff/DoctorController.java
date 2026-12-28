package com.clinicpilot.staff;

import java.util.List;
import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.staff.DoctorService.CredentialsRequest;
import com.clinicpilot.staff.DoctorService.DoctorResponse;
import com.clinicpilot.staff.DoctorService.ScheduleRequest;
import com.clinicpilot.staff.DoctorService.SessionDto;

import jakarta.validation.Valid;

/** The clinic's doctors and their working hours. */
@RestController
@RequestMapping("/api/v1/doctors")
@PreAuthorize("hasAnyRole('DOCTOR', 'RECEPTIONIST')")
public class DoctorController {

    private final DoctorService doctorService;

    public DoctorController(DoctorService doctorService) {
        this.doctorService = doctorService;
    }

    @GetMapping
    public List<DoctorResponse> list() {
        return doctorService.listDoctors();
    }

    @GetMapping("/{id}/schedule")
    public List<SessionDto> schedule(@PathVariable("id") UUID id) {
        return doctorService.getSchedule(id);
    }

    /** Qualification, speciality and registration number. Clinic owner, or the doctor for their own. */
    @PutMapping("/{id}/credentials")
    @PreAuthorize("hasRole('DOCTOR')")
    public DoctorResponse updateCredentials(@PathVariable("id") UUID id,
                                            @Valid @RequestBody CredentialsRequest request,
                                            @AuthenticationPrincipal Jwt jwt) {
        return doctorService.updateCredentials(id, request, CurrentUser.from(jwt));
    }

    /** Replaces the whole weekly schedule. Clinic owner, or the doctor for their own hours. */
    @PutMapping("/{id}/schedule")
    @PreAuthorize("hasRole('DOCTOR')")
    public List<SessionDto> replaceSchedule(@PathVariable("id") UUID id,
                                            @Valid @RequestBody ScheduleRequest request,
                                            @AuthenticationPrincipal Jwt jwt) {
        return doctorService.replaceSchedule(id, request.sessions(), CurrentUser.from(jwt));
    }
}
