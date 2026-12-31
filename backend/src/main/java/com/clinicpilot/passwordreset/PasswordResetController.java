package com.clinicpilot.passwordreset;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** "Forgot password": public, because the person cannot sign in. */
@RestController
@RequestMapping("/api/v1/public/password-reset")
public class PasswordResetController {

    private final PasswordResetService service;

    public PasswordResetController(PasswordResetService service) {
        this.service = service;
    }

    /** Answers the same whether or not the number has a login. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Requested request(@Valid @RequestBody ResetRequest request) {
        return new Requested(service.request(request.phone()));
    }

    @PostMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void complete(@PathVariable("id") UUID id, @Valid @RequestBody NewPasswordRequest request) {
        service.complete(id, request.code().trim(), request.password());
    }

    public record ResetRequest(@NotBlank(message = "Mobile number is required") String phone) {
    }

    public record Requested(UUID resetId) {
    }

    public record NewPasswordRequest(
            @NotNull(message = "Enter the 6-digit code")
            @Pattern(regexp = "\\s*\\d{6}\\s*", message = "Enter the 6-digit code")
            String code,

            @NotNull(message = "Password is required")
            @Size(min = 8, max = 72, message = "Password must be 8 to 72 characters")
            String password) {

        /** Records print every field; this one must never print a password. */
        @Override
        public String toString() {
            return "NewPasswordRequest[...]";
        }
    }
}
