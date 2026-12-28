package com.clinicpilot.recall;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.recall.RecallWorkflowDtos.CompleteRequest;
import com.clinicpilot.recall.RecallWorkflowDtos.ContactRequest;
import com.clinicpilot.recall.RecallWorkflowDtos.ContactResponse;
import com.clinicpilot.recall.RecallWorkflowDtos.RecallState;
import com.clinicpilot.recall.RecallWorkflowDtos.SnoozeRequest;
import com.clinicpilot.security.CurrentUser;

import jakarta.validation.Valid;

/** What staff do about one recall. For all staff of the clinic. */
@RestController
@RequestMapping("/api/v1/recalls/{recallId}")
public class RecallWorkflowController {

    private final RecallWorkflowService workflow;

    public RecallWorkflowController(RecallWorkflowService workflow) {
        this.workflow = workflow;
    }

    @GetMapping("/contacts")
    public List<ContactResponse> contacts(@PathVariable("recallId") UUID recallId) {
        return workflow.contacts(recallId);
    }

    @PostMapping("/contacts")
    @ResponseStatus(HttpStatus.CREATED)
    public RecallState recordContact(@PathVariable("recallId") UUID recallId,
                                     @Valid @RequestBody ContactRequest request,
                                     @AuthenticationPrincipal Jwt jwt) {
        return workflow.recordContact(recallId, request, CurrentUser.from(jwt));
    }

    @PostMapping("/snooze")
    public RecallState snooze(@PathVariable("recallId") UUID recallId, @Valid @RequestBody SnoozeRequest request,
                              @AuthenticationPrincipal Jwt jwt) {
        return workflow.snooze(recallId, request.until(), CurrentUser.from(jwt));
    }

    @PostMapping("/complete")
    public RecallState complete(@PathVariable("recallId") UUID recallId,
                                @Valid @RequestBody(required = false) CompleteRequest request,
                                @AuthenticationPrincipal Jwt jwt) {
        return workflow.complete(recallId, request == null ? null : request.note(), CurrentUser.from(jwt));
    }

    @PostMapping("/reopen")
    public RecallState reopen(@PathVariable("recallId") UUID recallId, @AuthenticationPrincipal Jwt jwt) {
        return workflow.reopen(recallId, CurrentUser.from(jwt));
    }
}
