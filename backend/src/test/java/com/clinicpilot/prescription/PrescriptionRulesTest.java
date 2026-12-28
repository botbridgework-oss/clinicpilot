package com.clinicpilot.prescription;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.clinicpilot.appointment.AppointmentStatus;
import com.clinicpilot.prescription.Prescription.Status;
import com.clinicpilot.prescription.PrescriptionItem.Line;
import com.clinicpilot.prescription.PrescriptionRules.Problem;
import com.clinicpilot.security.CurrentUser;

/**
 * Who may write, change, sign and read a prescription, and what must be
 * filled in before signing. Pure unit test: no database. Medicine lines are
 * synthetic test data.
 */
class PrescriptionRulesTest {

    private static final UUID CLINIC = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();

    private static final CurrentUser AUTHOR = new CurrentUser(AUTHOR_ID, CLINIC, "DOCTOR", "Dr. Test Alpha", false);
    private static final CurrentUser OWNER_DOCTOR =
            new CurrentUser(UUID.randomUUID(), CLINIC, "DOCTOR", "Dr. Test Owner", true);
    private static final CurrentUser RECEPTIONIST =
            new CurrentUser(UUID.randomUUID(), CLINIC, "RECEPTIONIST", "Reception Alpha", false);

    private static final Line COMPLETE = new Line("Synthetic Medicine 1", "500 mg", "1-0-1", "5 days", "After food");

    @Nested
    class Authorisation {

        @Test
        void onlyTheDoctorOfTheAppointmentCanStartAPrescription() {
            assertThat(PrescriptionRules.canCreate(AUTHOR, AUTHOR_ID)).isTrue();
            // Being a doctor, or even the clinic owner, is not enough.
            assertThat(PrescriptionRules.canCreate(OWNER_DOCTOR, AUTHOR_ID)).isFalse();
            assertThat(PrescriptionRules.canCreate(RECEPTIONIST, AUTHOR_ID)).isFalse();
        }

        @Test
        void aReceptionistCannotWriteEvenIfTheIdsWereToMatch() {
            CurrentUser receptionistWithSameId =
                    new CurrentUser(AUTHOR_ID, CLINIC, "RECEPTIONIST", "Reception Alpha", false);

            assertThat(PrescriptionRules.canCreate(receptionistWithSameId, AUTHOR_ID)).isFalse();
            assertThat(PrescriptionRules.canEdit(receptionistWithSameId, AUTHOR_ID, Status.DRAFT)).isFalse();
        }

        @Test
        void onlyTheAuthorCanChangeADraft() {
            assertThat(PrescriptionRules.canEdit(AUTHOR, AUTHOR_ID, Status.DRAFT)).isTrue();
            assertThat(PrescriptionRules.canEdit(OWNER_DOCTOR, AUTHOR_ID, Status.DRAFT)).isFalse();
            assertThat(PrescriptionRules.canEdit(RECEPTIONIST, AUTHOR_ID, Status.DRAFT)).isFalse();
        }

        @Test
        void nobodyCanChangeASignedPrescriptionNotEvenItsAuthor() {
            assertThat(PrescriptionRules.canEdit(AUTHOR, AUTHOR_ID, Status.FINALIZED)).isFalse();
            assertThat(PrescriptionRules.canEdit(OWNER_DOCTOR, AUTHOR_ID, Status.FINALIZED)).isFalse();
        }

        @Test
        void draftsAreForDoctorsSignedPrescriptionsForAllStaff() {
            assertThat(PrescriptionRules.canView(AUTHOR, Status.DRAFT)).isTrue();
            assertThat(PrescriptionRules.canView(OWNER_DOCTOR, Status.DRAFT)).isTrue();
            assertThat(PrescriptionRules.canView(RECEPTIONIST, Status.DRAFT)).isFalse();
            assertThat(PrescriptionRules.canView(RECEPTIONIST, Status.FINALIZED)).isTrue();
            assertThat(PrescriptionRules.canView(AUTHOR, Status.FINALIZED)).isTrue();
        }

        @Test
        void aPrescriptionNeedsAPatientWhoHasArrived() {
            assertThat(PrescriptionRules.visitAllowsPrescription(AppointmentStatus.CHECKED_IN)).isTrue();
            assertThat(PrescriptionRules.visitAllowsPrescription(AppointmentStatus.IN_CONSULTATION)).isTrue();
            assertThat(PrescriptionRules.visitAllowsPrescription(AppointmentStatus.COMPLETED)).isTrue();
            assertThat(PrescriptionRules.visitAllowsPrescription(AppointmentStatus.BOOKED)).isFalse();
            assertThat(PrescriptionRules.visitAllowsPrescription(AppointmentStatus.CANCELLED)).isFalse();
            assertThat(PrescriptionRules.visitAllowsPrescription(AppointmentStatus.NO_SHOW)).isFalse();
        }
    }

    @Nested
    class MissingFields {

        private static List<String> fields(List<Problem> problems) {
            return problems.stream().map(Problem::field).toList();
        }

        @Test
        void aCompletePrescriptionHasNothingMissing() {
            assertThat(PrescriptionRules.missingForSigning("Viral fever", List.of(COMPLETE), "SYN-MH-0001")).isEmpty();
        }

        @Test
        void adviceOnlyWithNoMedicinesCanBeSigned() {
            assertThat(PrescriptionRules.missingForSigning("Viral fever", List.of(), "SYN-MH-0001")).isEmpty();
        }

        @Test
        void theDiagnosisIsRequired() {
            for (String diagnosis : new String[] {null, "", "   "}) {
                assertThat(fields(PrescriptionRules.missingForSigning(diagnosis, List.of(COMPLETE), "SYN-MH-0001")))
                        .containsExactly("diagnosis");
            }
        }

        @Test
        void everyMedicineNeedsDosageFrequencyAndDurationButNotInstructions() {
            List<Problem> problems = PrescriptionRules.missingForSigning("Viral fever", List.of(
                    COMPLETE,
                    new Line("Synthetic Medicine 2", null, "1-0-1", " ", null),
                    new Line("Synthetic Medicine 3", "10 ml", null, "3 days", null)), "SYN-MH-0001");

            assertThat(fields(problems))
                    .containsExactly("items[1].dosage", "items[1].duration", "items[2].frequency");
            assertThat(problems.get(0).message()).isEqualTo("Enter the dosage for Synthetic Medicine 2");
            assertThat(problems.get(2).message()).isEqualTo("Enter the frequency for Synthetic Medicine 3");
        }

        @Test
        void aMedicineLineWithNoNameIsReportedByItsPosition() {
            List<Problem> problems = PrescriptionRules.missingForSigning("Viral fever",
                    List.of(new Line(" ", "500 mg", "1-0-1", "5 days", null)), "SYN-MH-0001");

            assertThat(fields(problems)).containsExactly("items[0].medicineName");
            assertThat(problems.get(0).message()).isEqualTo("Enter the name of medicine 1");
        }

        @Test
        void aDoctorWithNoRegistrationNumberCannotSign() {
            for (String registration : new String[] {null, " "}) {
                assertThat(fields(PrescriptionRules.missingForSigning("Viral fever", List.of(COMPLETE), registration)))
                        .containsExactly("doctor.registrationNo");
            }
        }

        @Test
        void everythingMissingIsReportedTogetherNotOneAtATime() {
            List<Problem> problems = PrescriptionRules.missingForSigning(null,
                    List.of(new Line("Synthetic Medicine 1", null, null, null, null)), null);

            assertThat(fields(problems)).containsExactly("diagnosis", "items[0].dosage", "items[0].frequency",
                    "items[0].duration", "doctor.registrationNo");
        }
    }
}
