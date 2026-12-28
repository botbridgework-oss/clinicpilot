package com.clinicpilot.recall;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.recall.RecallDtos.FollowUpRequest;
import com.clinicpilot.recall.RecallDtos.FollowUpResponse;
import com.clinicpilot.security.CurrentUser;

import jakarta.validation.Valid;

/** The follow-up of one visit: read by clinic staff, changed by doctors. */
@RestController
@RequestMapping("/api/v1/appointments/{appointmentId}/follow-up")
public class RecallController {

    private final RecallService recallService;

    public RecallController(RecallService recallService) {
        this.recallService = recallService;
    }

    @GetMapping
    public FollowUpResponse get(@PathVariable("appointmentId") UUID appointmentId,
                                @AuthenticationPrincipal Jwt jwt) {
        return recallService.get(appointmentId, CurrentUser.from(jwt));
    }

    @PutMapping
    public FollowUpResponse update(@PathVariable("appointmentId") UUID appointmentId,
                                   @Valid @RequestBody FollowUpRequest request,
                                   @AuthenticationPrincipal Jwt jwt) {
        return recallService.update(appointmentId, request, CurrentUser.from(jwt));
    }
}
