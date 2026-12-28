package com.clinicpilot.prescription;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.clinicpilot.appointment.AppointmentStatus;
import com.clinicpilot.security.CurrentUser;

/**
 * Who may do what to a prescription, and what a prescription must contain
 * before it can be signed. Pure rules with no database, so each is tested
 * directly.
 */
public final class PrescriptionRules {

    public static final int MAX_ITEMS = 30;

    private PrescriptionRules() {
    }

    /** A problem with one field. {@code field} uses the request's names, e.g. {@code items[2].dosage}. */
    public record Problem(String field, String message) {
    }

    /**
     * Only a doctor writes prescriptions, and only for their own patients'
     * visits: the appointment must be with the signed-in doctor.
     */
    public static boolean canCreate(CurrentUser user, UUID appointmentDoctorId) {
        return user.isDoctor() && user.userId().equals(appointmentDoctorId);
    }

    /** A prescription can be started once the patient has arrived, and not for a cancelled or missed visit. */
    public static boolean visitAllowsPrescription(AppointmentStatus status) {
        return status == AppointmentStatus.CHECKED_IN
                || status == AppointmentStatus.IN_CONSULTATION
                || status == AppointmentStatus.COMPLETED;
    }

    /** Only the doctor who wrote a draft may change, sign or discard it. Nobody may change a signed one. */
    public static boolean canEdit(CurrentUser user, UUID authorId, Prescription.Status status) {
        return status == Prescription.Status.DRAFT && user.isDoctor() && user.userId().equals(authorId);
    }

    /**
     * Drafts are working notes: visible to doctors only. A signed
     * prescription is visible to all clinic staff, so the front desk can
     * print it.
     */
    public static boolean canView(CurrentUser user, Prescription.Status status) {
        return status == Prescription.Status.FINALIZED || user.isDoctor();
    }

    /**
     * What is missing before the prescription can be signed. An empty list
     * means it is complete. A diagnosis is always required; medicines are
     * optional (advice alone is a valid prescription), but every medicine
     * line present must say how much, how often and for how long.
     */
    public static List<Problem> missingForSigning(String diagnosis, List<PrescriptionItem.Line> lines,
                                                  String doctorRegistrationNo) {
        List<Problem> problems = new ArrayList<>();
        if (isBlank(diagnosis)) {
            problems.add(new Problem("diagnosis", "Enter the diagnosis before signing"));
        }
        for (int i = 0; i < lines.size(); i++) {
            PrescriptionItem.Line line = lines.get(i);
            String prefix = "items[" + i + "].";
            String name = isBlank(line.medicineName()) ? "medicine " + (i + 1) : line.medicineName().trim();
            if (isBlank(line.medicineName())) {
                problems.add(new Problem(prefix + "medicineName", "Enter the name of medicine " + (i + 1)));
            }
            if (isBlank(line.dosage())) {
                problems.add(new Problem(prefix + "dosage", "Enter the dosage for " + name));
            }
            if (isBlank(line.frequency())) {
                problems.add(new Problem(prefix + "frequency", "Enter the frequency for " + name));
            }
            if (isBlank(line.duration())) {
                problems.add(new Problem(prefix + "duration", "Enter the duration for " + name));
            }
        }
        if (isBlank(doctorRegistrationNo)) {
            problems.add(new Problem("doctor.registrationNo",
                    "Your medical council registration number is not on file, and a prescription cannot be signed "
                            + "without it. Ask the clinic owner to have it added."));
        }
        return problems;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
