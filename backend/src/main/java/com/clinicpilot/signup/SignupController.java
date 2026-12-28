package com.clinicpilot.signup;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.security.AuthService.LoginResponse;
import com.clinicpilot.signup.SignupDtos.Availability;
import com.clinicpilot.signup.SignupDtos.ClinicSetupRequest;
import com.clinicpilot.signup.SignupDtos.StartRequest;
import com.clinicpilot.signup.SignupDtos.Started;
import com.clinicpilot.signup.SignupDtos.Verified;
import com.clinicpilot.signup.SignupDtos.VerifyRequest;

import jakarta.validation.Valid;

/** "Register your clinic": public, because the doctor has no login yet. */
@RestController
@RequestMapping("/api/v1/public/signup")
public class SignupController {

    private final SignupService service;

    public SignupController(SignupService service) {
        this.service = service;
    }

    @GetMapping
    public Availability availability() {
        return service.availability();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Started start(@Valid @RequestBody StartRequest request) {
        return service.start(request);
    }

    @PostMapping("/{id}/resend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resend(@PathVariable("id") UUID id) {
        service.resend(id);
    }

    @PostMapping("/{id}/verify")
    public Verified verify(@PathVariable("id") UUID id, @Valid @RequestBody VerifyRequest request) {
        return service.verify(id, request.code().trim());
    }

    /** Creates the clinic and signs its owner in. */
    @PostMapping("/clinic")
    @ResponseStatus(HttpStatus.CREATED)
    public LoginResponse createClinic(@Valid @RequestBody ClinicSetupRequest request) {
        return service.createClinic(request);
    }
}
