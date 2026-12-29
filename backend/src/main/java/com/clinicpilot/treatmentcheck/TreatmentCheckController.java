package com.clinicpilot.treatmentcheck;

import java.util.UUID;

import org.springframework.http.HttpStatus;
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
import com.clinicpilot.treatmentcheck.TreatmentCheckService.Answer;
import com.clinicpilot.treatmentcheck.TreatmentCheckService.DeskView;
import com.clinicpilot.treatmentcheck.TreatmentCheckService.PatientView;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/** "Did you get better?": the patient's page needs no sign-in, the token in its path is the key. */
@RestController
@RequestMapping("/api/v1")
public class TreatmentCheckController {

    public record AnswerRequest(@NotNull Answer answer) {
    }

    public record SettingRequest(@NotNull Boolean enabled) {
    }

    private final TreatmentCheckService service;

    public TreatmentCheckController(TreatmentCheckService service) {
        this.service = service;
    }

    @GetMapping("/public/treatment-checks/{token}")
    public PatientView view(@PathVariable("token") String token) {
        return service.view(token);
    }

    @PostMapping("/public/treatment-checks/{token}")
    public PatientView answer(@PathVariable("token") String token, @Valid @RequestBody AnswerRequest request) {
        return service.answer(token, request.answer());
    }

    @GetMapping("/treatment-checks")
    public DeskView desk() {
        return service.desk();
    }

    @PostMapping("/treatment-checks/{id}/handled")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void handled(@PathVariable("id") UUID id, @AuthenticationPrincipal Jwt jwt) {
        service.handled(id, CurrentUser.from(jwt));
    }

    @PutMapping("/treatment-checks/setting")
    public DeskView change(@Valid @RequestBody SettingRequest request, @AuthenticationPrincipal Jwt jwt) {
        service.switchTo(request.enabled(), CurrentUser.from(jwt));
        return service.desk();
    }
}
