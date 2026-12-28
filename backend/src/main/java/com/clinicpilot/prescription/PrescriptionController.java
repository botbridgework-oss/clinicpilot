package com.clinicpilot.prescription;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.prescription.PrescriptionDtos.CreateRequest;
import com.clinicpilot.prescription.PrescriptionDtos.PrescriptionResponse;
import com.clinicpilot.prescription.PrescriptionDtos.PrescriptionSummary;
import com.clinicpilot.prescription.PrescriptionDtos.SaveRequest;
import com.clinicpilot.prescription.PrescriptionDtos.SignRequest;
import com.clinicpilot.prescription.PrescriptionDtos.VisitPrescription;
import com.clinicpilot.prescription.PrescriptionService.PdfFile;
import com.clinicpilot.security.CurrentUser;

import jakarta.validation.Valid;

/**
 * Prescriptions. Reading is for all clinic staff (signed prescriptions) and
 * doctors (drafts too). Writing and signing are for doctors, and the service
 * narrows that to the doctor of the visit.
 */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAnyRole('DOCTOR', 'RECEPTIONIST')")
public class PrescriptionController {

    private final PrescriptionService prescriptionService;

    public PrescriptionController(PrescriptionService prescriptionService) {
        this.prescriptionService = prescriptionService;
    }

    @PostMapping("/prescriptions")
    @PreAuthorize("hasRole('DOCTOR')")
    public ResponseEntity<PrescriptionResponse> create(@Valid @RequestBody CreateRequest request,
                                                       @AuthenticationPrincipal Jwt jwt) {
        PrescriptionResponse created = prescriptionService.create(request.appointmentId(), CurrentUser.from(jwt));
        return ResponseEntity.created(URI.create("/api/v1/prescriptions/" + created.id())).body(created);
    }

    @GetMapping("/prescriptions/{id}")
    public PrescriptionResponse get(@PathVariable("id") UUID id, @AuthenticationPrincipal Jwt jwt) {
        return prescriptionService.get(id, CurrentUser.from(jwt));
    }

    /** A patient's prescription history, newest first. */
    @GetMapping("/prescriptions")
    public List<PrescriptionSummary> history(@RequestParam(name = "patientId") UUID patientId,
                                             @AuthenticationPrincipal Jwt jwt) {
        return prescriptionService.history(patientId, CurrentUser.from(jwt));
    }

    /** The prescription of a visit, or whether the caller may start one. */
    @GetMapping("/appointments/{id}/prescription")
    public VisitPrescription forVisit(@PathVariable("id") UUID appointmentId, @AuthenticationPrincipal Jwt jwt) {
        return prescriptionService.forVisit(appointmentId, CurrentUser.from(jwt));
    }

    @PutMapping("/prescriptions/{id}")
    @PreAuthorize("hasRole('DOCTOR')")
    public PrescriptionResponse save(@PathVariable("id") UUID id, @Valid @RequestBody SaveRequest request,
                                     @AuthenticationPrincipal Jwt jwt) {
        return prescriptionService.save(id, request, CurrentUser.from(jwt));
    }

    @PostMapping("/prescriptions/{id}/sign")
    @PreAuthorize("hasRole('DOCTOR')")
    public PrescriptionResponse sign(@PathVariable("id") UUID id, @Valid @RequestBody SignRequest request,
                                     @AuthenticationPrincipal Jwt jwt) {
        return prescriptionService.sign(id, request.version(), CurrentUser.from(jwt));
    }

    @DeleteMapping("/prescriptions/{id}")
    @PreAuthorize("hasRole('DOCTOR')")
    public ResponseEntity<Void> discard(@PathVariable("id") UUID id, @AuthenticationPrincipal Jwt jwt) {
        prescriptionService.discard(id, CurrentUser.from(jwt));
        return ResponseEntity.noContent().build();
    }

    /** The A4 PDF, shown in the browser for preview and printing. */
    @GetMapping("/prescriptions/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable("id") UUID id, @AuthenticationPrincipal Jwt jwt) {
        PdfFile file = prescriptionService.pdf(id, CurrentUser.from(jwt));
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(file.filename()).build().toString())
                // A medical document: never kept in a shared or browser cache.
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(file.content());
    }
}
