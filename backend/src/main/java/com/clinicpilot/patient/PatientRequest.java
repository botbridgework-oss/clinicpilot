package com.clinicpilot.patient;

import java.time.LocalDate;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body for creating and updating a patient.
 *
 * <p>Give either {@code dateOfBirth} or {@code ageYears}; if both are sent the
 * date of birth wins. {@code version} is required on update and ignored on
 * create. The clinic is never part of the request.
 */
public record PatientRequest(
        @NotBlank(message = "Name is required")
        @Size(max = 120, message = "Name must be at most 120 characters")
        String fullName,

        @NotBlank(message = "Mobile number is required")
        String phone,

        @PastOrPresent(message = "Date of birth cannot be in the future")
        LocalDate dateOfBirth,

        @Min(value = 0, message = "Age cannot be negative")
        @Max(value = 120, message = "Age must be 120 or less")
        Integer ageYears,

        @NotNull(message = "Gender is required")
        Gender gender,

        @Size(max = 500, message = "Address must be at most 500 characters")
        String address,

        @Size(max = 80, message = "City must be at most 80 characters")
        String city,

        @Pattern(regexp = "^$|^[1-9][0-9]{5}$", message = "PIN code must be 6 digits")
        String pincode,

        BloodGroup bloodGroup,

        @Size(max = 500, message = "Allergies must be at most 500 characters")
        String allergies,

        @Size(max = 2000, message = "Notes must be at most 2000 characters")
        String medicalNotes,

        boolean whatsappOptIn,

        Long version) {
}
