package com.clinicpilot.prescription.pdf;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Everything that appears on a printed prescription, and nothing else. It is
 * a plain copy of what the doctor entered plus the clinic's and doctor's
 * details; the PDF code adds no medical content of its own.
 *
 * <p>Any text field may be null or blank; the layout then simply leaves that
 * part out.
 *
 * @param draft    true until the doctor signs; a draft is marked as not valid on every page
 * @param signedAt when the doctor signed; null for a draft
 * @param vitals   label to value, in display order, e.g. "BP" to "120/80"
 */
public record PrescriptionDocument(
        Clinic clinic,
        Doctor doctor,
        PatientInfo patient,
        LocalDate visitDate,
        boolean draft,
        Instant signedAt,
        Map<String, String> vitals,
        String complaints,
        String diagnosis,
        String advice,
        LocalDate followUpDate,
        List<Item> items) {

    public record Clinic(String name, String tagline, String addressLine1, String addressLine2, String city,
                         String state, String pincode, String phone, String email, String footer) {
    }

    public record Doctor(String fullName, String qualification, String specialization, String registrationNo) {
    }

    /** @param gender as displayed, e.g. "Female" */
    public record PatientInfo(String fullName, String patientCode, Integer ageYears, boolean ageEstimated,
                              String gender, String phone) {
    }

    public record Item(String medicineName, String dosage, String frequency, String duration, String instructions) {
    }
}
