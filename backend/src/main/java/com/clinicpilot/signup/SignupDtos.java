package com.clinicpilot.signup;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import com.clinicpilot.staff.DoctorService.SessionDto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** What the registration pages send and receive. No request carries a clinic id. */
public final class SignupDtos {

    private SignupDtos() {
    }

    public record Availability(boolean open) {
    }

    /** @param leaveBlank a field hidden from people; only form-filling bots fill it */
    public record StartRequest(
            @NotBlank(message = "Full name is required")
            @Size(max = 120, message = "Full name must be at most 120 characters")
            String fullName,

            @NotBlank(message = "Email is required")
            @Email(regexp = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$", message = "Enter a valid email address")
            @Size(max = 160, message = "Email must be at most 160 characters")
            String email,

            @NotBlank(message = "Mobile number is required")
            String phone,

            @NotNull(message = "Password is required")
            @Size(min = 8, max = 72, message = "Password must be 8 to 72 characters")
            String password,

            @NotBlank(message = "Confirm your password")
            String confirmPassword,

            String leaveBlank) {

        /** Records print every field; this one must never print a password. */
        @Override
        public String toString() {
            return "StartRequest[...]";
        }
    }

    public record Started(UUID signupId) {
    }

    public record VerifyRequest(
            @NotBlank(message = "Enter the 6-digit code")
            @Pattern(regexp = "^\\s*[0-9]{6}\\s*$", message = "Enter the 6-digit code")
            String code) {
    }

    /** @param setupToken shown once; needed to create the clinic */
    public record Verified(String setupToken) {
    }

    public record ClinicSetupRequest(
            @NotBlank(message = "Verify your email first")
            String setupToken,

            @NotBlank(message = "Clinic name is required")
            @Size(max = 120, message = "Clinic name must be at most 120 characters")
            String name,

            @NotBlank(message = "Speciality is required")
            @Size(max = 120, message = "Speciality must be at most 120 characters")
            String speciality,

            @NotBlank(message = "Address is required")
            @Size(max = 200, message = "Address must be at most 200 characters")
            String address,

            @NotBlank(message = "City is required")
            @Size(max = 80, message = "City must be at most 80 characters")
            String city,

            @NotBlank(message = "State is required")
            @Size(max = 80, message = "State must be at most 80 characters")
            String state,

            @NotBlank(message = "PIN code is required")
            @Pattern(regexp = "^\\s*[1-9][0-9]{5}\\s*$", message = "PIN code must be 6 digits")
            String pincode,

            @NotBlank(message = "Clinic mobile number is required")
            String phone,

            @NotNull(message = "Consultation fee is required")
            @DecimalMin(value = "0", message = "Consultation fee cannot be negative")
            @Digits(integer = 6, fraction = 2, message = "Enter a valid amount in rupees")
            BigDecimal consultationFee,

            @NotEmpty(message = "Choose at least one working day")
            @Size(max = 28, message = "Too many sessions")
            List<@Valid @NotNull SessionDto> sessions) {
    }
}
