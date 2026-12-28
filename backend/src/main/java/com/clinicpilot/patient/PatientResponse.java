package com.clinicpilot.patient;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.UUID;

public record PatientResponse(
        UUID id,
        String patientCode,
        String fullName,
        String phone,
        LocalDate dateOfBirth,
        boolean dobEstimated,
        Integer ageYears,
        Gender gender,
        String address,
        String city,
        String pincode,
        BloodGroup bloodGroup,
        String allergies,
        String medicalNotes,
        boolean whatsappOptIn,
        Instant createdAt,
        Instant updatedAt,
        long version) {

    public static PatientResponse from(Patient patient, LocalDate today) {
        Integer age = patient.getDateOfBirth() == null
                ? null
                : Period.between(patient.getDateOfBirth(), today).getYears();
        return new PatientResponse(
                patient.getId(),
                patient.getPatientCode(),
                patient.getFullName(),
                patient.getPhone(),
                patient.getDateOfBirth(),
                patient.isDobEstimated(),
                age,
                patient.getGender(),
                patient.getAddress(),
                patient.getCity(),
                patient.getPincode(),
                patient.getBloodGroup(),
                patient.getAllergies(),
                patient.getMedicalNotes(),
                patient.isWhatsappOptIn(),
                patient.getCreatedAt(),
                patient.getUpdatedAt(),
                patient.getVersion());
    }
}
