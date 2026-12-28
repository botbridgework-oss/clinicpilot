package com.clinicpilot.notification;

import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.common.PageResponse;
import com.clinicpilot.notification.NotificationService.NotificationResponse;
import com.clinicpilot.notification.NotificationService.ProviderStatus;
import com.clinicpilot.security.CurrentUser;

/** WhatsApp message history for the signed-in clinic. */
@RestController
@RequestMapping("/api/v1/notifications")
@PreAuthorize("hasAnyRole('DOCTOR', 'RECEPTIONIST')")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /** Whether WhatsApp is disabled, simulated or live. Contains no credentials. */
    @GetMapping("/provider")
    public ProviderStatus provider() {
        return notificationService.providerStatus();
    }

    @GetMapping
    public PageResponse<NotificationResponse> history(
            @RequestParam(name = "status", required = false) NotificationStatus status,
            @RequestParam(name = "type", required = false) NotificationType type,
            @RequestParam(name = "patientId", required = false) UUID patientId,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return notificationService.history(status, type, patientId, page, size);
    }

    /** Sends a failed message again. */
    @PostMapping("/{id}/retry")
    public NotificationResponse retry(@PathVariable("id") UUID id, @AuthenticationPrincipal Jwt jwt) {
        return notificationService.retry(id, CurrentUser.from(jwt));
    }
}
