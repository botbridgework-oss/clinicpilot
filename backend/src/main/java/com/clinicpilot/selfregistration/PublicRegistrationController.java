package com.clinicpilot.selfregistration;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.selfregistration.SelfRegistrationService.PublicClinic;
import com.clinicpilot.selfregistration.SelfRegistrationService.SubmitRequest;

import jakarta.validation.Valid;

/**
 * The form a patient opens from the clinic's QR code. No sign-in: the token
 * in the address identifies the clinic. It can show the clinic's name and
 * accept a registration request, and nothing else.
 */
@RestController
@RequestMapping("/api/v1/public/registration/{token}")
public class PublicRegistrationController {

    private final SelfRegistrationService service;

    public PublicRegistrationController(SelfRegistrationService service) {
        this.service = service;
    }

    @GetMapping
    public PublicClinic clinic(@PathVariable("token") String token) {
        return service.clinicFor(token);
    }

    /** Returns nothing about the saved request, so the form cannot be used to look anyone up. */
    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void submit(@PathVariable("token") String token, @Valid @RequestBody SubmitRequest request) {
        service.submit(token, request);
    }
}
