package com.clinicpilot.report;

import java.time.LocalDate;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.report.ReportService.ReportResponse;
import com.clinicpilot.security.CurrentUser;

/** Clinic reports. The clinic always comes from the access token. */
@RestController
@RequestMapping("/api/v1/reports")
@PreAuthorize("hasAnyRole('DOCTOR', 'RECEPTIONIST')")
public class ReportController {

    private static final MediaType CSV = new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8);

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    /** Dates are inclusive and default to today; the range can cover at most 366 days. */
    @GetMapping("/summary")
    public ReportResponse summary(
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "doctorId", required = false) UUID doctorId,
            @AuthenticationPrincipal Jwt jwt) {
        return reportService.summary(from, to, doctorId, CurrentUser.from(jwt));
    }

    /** One row per day of the range, as a CSV download. */
    @GetMapping("/daily.csv")
    public ResponseEntity<String> dailyCsv(
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "doctorId", required = false) UUID doctorId,
            @AuthenticationPrincipal Jwt jwt) {
        String csv = reportService.dailyCsv(from, to, doctorId, CurrentUser.from(jwt));
        String name = "clinicpilot-daily-report" + (from == null ? "" : "-" + from) + (to == null ? "" : "-to-" + to)
                + ".csv";
        return ResponseEntity.ok()
                .contentType(CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(csv);
    }
}
