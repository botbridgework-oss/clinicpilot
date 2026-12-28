package com.clinicpilot.recall;

import java.time.LocalDate;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.recall.RecallDashboardDtos.Category;
import com.clinicpilot.recall.RecallDashboardDtos.Dashboard;
import com.clinicpilot.recall.RecallDashboardDtos.FollowUpStatus;

/** The patient recall dashboard, for all staff of the clinic. Read-only. */
@RestController
@RequestMapping("/api/v1/recalls")
public class RecallDashboardController {

    private final RecallDashboardService dashboardService;

    public RecallDashboardController(RecallDashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping
    public Dashboard dashboard(
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "doctorId", required = false) UUID doctorId,
            @RequestParam(name = "q", required = false) String search,
            @RequestParam(name = "category", required = false) Category category,
            @RequestParam(name = "status", required = false) FollowUpStatus status,
            @RequestParam(name = "minDaysOverdue", required = false) Integer minDaysOverdue,
            @RequestParam(name = "sort", required = false) String sort,
            @RequestParam(name = "direction", required = false) String direction,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return dashboardService.dashboard(from, to, doctorId, search, category, status, minDaysOverdue, sort,
                direction, page, size);
    }
}
