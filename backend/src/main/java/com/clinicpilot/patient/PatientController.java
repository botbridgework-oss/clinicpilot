package com.clinicpilot.patient;

import java.net.URI;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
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
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.common.PageResponse;
import com.clinicpilot.security.CurrentUser;

import jakarta.validation.Valid;

/**
 * Patient registration and records. Doctors and receptionists have the same
 * access here. The clinic always comes from the access token.
 */
@RestController
@RequestMapping("/api/v1/patients")
@PreAuthorize("hasAnyRole('DOCTOR', 'RECEPTIONIST')")
public class PatientController {

    private final PatientService patientService;

    public PatientController(PatientService patientService) {
        this.patientService = patientService;
    }

    @PostMapping
    public ResponseEntity<PatientResponse> create(@Valid @RequestBody PatientRequest request,
                                                  @AuthenticationPrincipal Jwt jwt) {
        PatientResponse created = patientService.create(request, CurrentUser.from(jwt));
        return ResponseEntity.created(URI.create("/api/v1/patients/" + created.id())).body(created);
    }

    @GetMapping
    public PageResponse<PatientResponse> list(
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestParam(name = "sort", defaultValue = "createdAt,desc") String sort) {
        return patientService.search(query, page, size, sort);
    }

    @GetMapping("/{id}")
    public PatientResponse get(@PathVariable("id") UUID id) {
        return patientService.get(id);
    }

    @PutMapping("/{id}")
    public PatientResponse update(@PathVariable("id") UUID id,
                                  @Valid @RequestBody PatientRequest request,
                                  @AuthenticationPrincipal Jwt jwt) {
        return patientService.update(id, request, CurrentUser.from(jwt));
    }
}
