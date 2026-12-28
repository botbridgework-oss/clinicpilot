package com.clinicpilot.recall;

import static com.clinicpilot.support.TestClockConfig.TODAY;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.clinicpilot.support.IntegrationTestBase;

/**
 * The patient recall dashboard against the real PostgreSQL schema: which
 * patients it lists, how each one's follow-up status is worked out, the five
 * summary figures, filters, search, sorting, paging and clinic isolation.
 * The clock is frozen on {@code TODAY}. All patients are synthetic.
 */
class RecallDashboardIntegrationTest extends IntegrationTestBase {

    private static final String RECALLS = "/api/v1/recalls";

    @Autowired
    private RecallJobs jobs;

    private String doctorA;
    private String receptionistA;
    private String doctorB;
    private int tokens;

    @BeforeEach
    void arrange() throws Exception {
        doctorA = tokenFor(DOCTOR_A_PHONE);
        receptionistA = tokenFor(RECEPTIONIST_A_PHONE);
        doctorB = tokenFor(DOCTOR_B_PHONE);

        // Overdue by 10 days, and has not come back or booked.
        UUID asha = patient(CLINIC_A, "P-000001", "Asha Synthetic", "+910000000111", true);
        recall(CLINIC_A, asha, DOCTOR_A, visit(CLINIC_A, asha, DOCTOR_A, TODAY.minusDays(30), "COMPLETED"),
                TODAY.minusDays(10), "Bring the blood test report.", 2);

        // Follow-up still ahead; has not agreed to WhatsApp messages.
        UUID bela = patient(CLINIC_A, "P-000002", "Bela Synthetic", "+910000000112", false);
        recall(CLINIC_A, bela, DOCTOR_A, visit(CLINIC_A, bela, DOCTOR_A, TODAY.minusDays(5), "COMPLETED"),
                TODAY.plusDays(7), null, 1);

        // Seen by the other doctor; no follow-up was ever given.
        UUID chitra = patient(CLINIC_A, "P-000003", "Chitra Synthetic", "+910000000113", true);
        visit(CLINIC_A, chitra, DOCTOR_A2, TODAY.minusDays(20), "COMPLETED");

        // Was due 15 days ago, and came back 12 days ago.
        UUID deepa = patient(CLINIC_A, "P-000004", "Deepa Synthetic", "+910000000114", true);
        recall(CLINIC_A, deepa, DOCTOR_A, visit(CLINIC_A, deepa, DOCTOR_A, TODAY.minusDays(40), "COMPLETED"),
                TODAY.minusDays(15), null, 1);
        visit(CLINIC_A, deepa, DOCTOR_A, TODAY.minusDays(12), "COMPLETED");

        // Was due 3 days ago, but has an appointment booked.
        UUID esha = patient(CLINIC_A, "P-000005", "Esha Synthetic", "+910000000115", true);
        recall(CLINIC_A, esha, DOCTOR_A, visit(CLINIC_A, esha, DOCTOR_A, TODAY.minusDays(30), "COMPLETED"),
                TODAY.minusDays(3), null, 0);
        visit(CLINIC_A, esha, DOCTOR_A, TODAY.plusDays(2), "BOOKED");

        // Due today.
        UUID farah = patient(CLINIC_A, "P-000006", "Farah Synthetic", "+910000000116", true);
        recall(CLINIC_A, farah, DOCTOR_A, visit(CLINIC_A, farah, DOCTOR_A, TODAY.minusDays(7), "COMPLETED"),
                TODAY, null, 1);

        // Registered but never seen: not on the dashboard.
        patient(CLINIC_A, "P-000007", "Gita Synthetic", "+910000000117", true);

        // Another clinic.
        UUID hema = patient(CLINIC_B, "P-000001", "Hema Synthetic", "+910000000211", true);
        recall(CLINIC_B, hema, DOCTOR_B, visit(CLINIC_B, hema, DOCTOR_B, TODAY.minusDays(30), "COMPLETED"),
                TODAY.minusDays(20), null, 1);

        // The statuses are stored; the background job works them out.
        jobs.refreshStatuses();
    }

    // -- arranging -----------------------------------------------------------

    private UUID patient(UUID clinic, String code, String name, String phone, boolean optIn) {
        UUID id = UUID.randomUUID();
        ownerJdbc.update("""
                insert into patients (id, clinic_id, patient_code, full_name, phone, gender, whatsapp_opt_in,
                                      whatsapp_opt_in_at)
                values (?, ?, ?, ?, ?, 'FEMALE', ?, case when ? then now() end)
                """, id, clinic, code, name, phone, optIn, optIn);
        return id;
    }

    private UUID visit(UUID clinic, UUID patientId, UUID doctorId, LocalDate date, String status) {
        UUID id = UUID.randomUUID();
        if ("COMPLETED".equals(status)) {
            ownerJdbc.update("""
                    insert into appointments (id, clinic_id, patient_id, doctor_id, appointment_date, type, status,
                                              token_number, checked_in_at, started_at, completed_at)
                    values (?, ?, ?, ?, ?, 'WALK_IN', 'COMPLETED', ?, now(), now(), now())
                    """, id, clinic, patientId, doctorId, date, ++tokens);
        } else {
            ownerJdbc.update("""
                    insert into appointments (id, clinic_id, patient_id, doctor_id, appointment_date, slot_time,
                                              type, status)
                    values (?, ?, ?, ?, ?, '10:00', 'SCHEDULED', ?)
                    """, id, clinic, patientId, doctorId, date, status);
        }
        return id;
    }

    private void recall(UUID clinic, UUID patientId, UUID doctorId, UUID appointmentId, LocalDate followUpDate,
                        String instructions, int reminderDays) {
        ownerJdbc.update("""
                insert into patient_recalls (clinic_id, patient_id, doctor_id, appointment_id, follow_up_date,
                                             instructions, reminder_days_before, created_by, updated_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, clinic, patientId, doctorId, appointmentId, followUpDate, instructions, reminderDays, doctorId,
                doctorId);
    }

    private ResultActions dashboard(String token, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get(RECALLS).header(HttpHeaders.AUTHORIZATION, bearer(token));
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(request);
    }

    // -- what is listed ------------------------------------------------------

    @Test
    void listsEveryPatientWhoHasBeenSeenMostOverdueFirstWithTheSummary() throws Exception {
        dashboard(doctorA).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(6))
                .andExpect(jsonPath("$.items[0].patientName").value("Asha Synthetic"))
                .andExpect(jsonPath("$.items[*].patientName", containsInAnyOrder("Asha Synthetic", "Bela Synthetic",
                        "Chitra Synthetic", "Deepa Synthetic", "Esha Synthetic", "Farah Synthetic")))
                .andExpect(jsonPath("$.summary.withFollowUp").value(5))
                .andExpect(jsonPath("$.summary.withoutFollowUpDate").value(1))
                .andExpect(jsonPath("$.summary.overdue").value(1))
                .andExpect(jsonPath("$.summary.futureFollowUps").value(1))
                .andExpect(jsonPath("$.summary.doNotContact").value(1));
    }

    @Test
    void aRowCarriesThePatientDoctorDatesDaysOverdueAndStatus() throws Exception {
        dashboard(doctorA, "q", "Asha").andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].patientCode").value("P-000001"))
                .andExpect(jsonPath("$.items[0].phone").value("+910000000111"))
                .andExpect(jsonPath("$.items[0].doctorName").value("Dr. Test Alpha"))
                .andExpect(jsonPath("$.items[0].lastVisit").value(TODAY.minusDays(30).toString()))
                .andExpect(jsonPath("$.items[0].followUpDate").value(TODAY.minusDays(10).toString()))
                .andExpect(jsonPath("$.items[0].daysOverdue").value(10))
                .andExpect(jsonPath("$.items[0].status").value("OVERDUE"))
                .andExpect(jsonPath("$.items[0].instructions").value("Bring the blood test report."))
                .andExpect(jsonPath("$.items[0].reminderDaysBefore").value(2))
                .andExpect(jsonPath("$.items[0].doNotContact").value(false));
    }

    @Test
    void theStatusFollowsTheDateAndWhetherThePatientCameBackOrBooked() throws Exception {
        dashboard(doctorA, "category", "OVERDUE")
                .andExpect(jsonPath("$.items[*].patientName", contains("Asha Synthetic")));
        dashboard(doctorA, "category", "DUE_TODAY")
                .andExpect(jsonPath("$.items[*].patientName", contains("Farah Synthetic")))
                .andExpect(jsonPath("$.items[0].daysOverdue").value(0));
        dashboard(doctorA, "category", "UPCOMING")
                .andExpect(jsonPath("$.items[*].patientName", contains("Bela Synthetic")));
        dashboard(doctorA, "category", "BOOKED")
                .andExpect(jsonPath("$.items[*].patientName", contains("Esha Synthetic")))
                .andExpect(jsonPath("$.items[0].daysOverdue").value(0));
        dashboard(doctorA, "category", "COMPLETED")
                .andExpect(jsonPath("$.items[*].patientName", contains("Deepa Synthetic")))
                .andExpect(jsonPath("$.items[0].lastVisit").value(TODAY.minusDays(12).toString()));
        dashboard(doctorA, "category", "NO_FOLLOW_UP")
                .andExpect(jsonPath("$.items[*].patientName", contains("Chitra Synthetic")))
                .andExpect(jsonPath("$.items[0].followUpDate").value(nullValue()))
                .andExpect(jsonPath("$.items[0].doctorName").value("Dr. Test Alpha Two"));
    }

    @Test
    void thePillsNarrowTheTableButNotTheSummary() throws Exception {
        dashboard(doctorA, "category", "WITH_FOLLOW_UP").andExpect(jsonPath("$.totalItems").value(5));
        dashboard(doctorA, "category", "DO_NOT_CONTACT")
                .andExpect(jsonPath("$.items[*].patientName", contains("Bela Synthetic")))
                .andExpect(jsonPath("$.items[0].doNotContact").value(true))
                .andExpect(jsonPath("$.summary.withFollowUp").value(5))
                .andExpect(jsonPath("$.summary.overdue").value(1));
    }

    // -- filters, search, sorting, paging ------------------------------------

    @Test
    void searchesByNamePatientNumberAndPhone() throws Exception {
        dashboard(doctorA, "q", "bela").andExpect(jsonPath("$.items[*].patientName", contains("Bela Synthetic")));
        dashboard(doctorA, "q", "P-000003")
                .andExpect(jsonPath("$.items[*].patientName", contains("Chitra Synthetic")));
        dashboard(doctorA, "q", "00000 00116")
                .andExpect(jsonPath("$.items[*].patientName", contains("Farah Synthetic")));
        dashboard(doctorA, "q", "100%").andExpect(jsonPath("$.totalItems").value(0));
    }

    @Test
    void theDoctorAndDateRangeApplyToTheSummaryAsWell() throws Exception {
        dashboard(doctorA, "doctorId", DOCTOR_A2.toString())
                .andExpect(jsonPath("$.items[*].patientName", contains("Chitra Synthetic")))
                .andExpect(jsonPath("$.summary.withFollowUp").value(0))
                .andExpect(jsonPath("$.summary.withoutFollowUpDate").value(1));

        // Follow-up dates in the last two weeks: Asha (10 days ago), Esha (3) and Farah (today).
        dashboard(doctorA, "from", TODAY.minusDays(14).toString(), "to", TODAY.toString())
                .andExpect(jsonPath("$.items[*].patientName",
                        containsInAnyOrder("Asha Synthetic", "Esha Synthetic", "Farah Synthetic")))
                .andExpect(jsonPath("$.summary.withFollowUp").value(3))
                .andExpect(jsonPath("$.summary.futureFollowUps").value(0));
    }

    @Test
    void theAdvancedFiltersNarrowByStatusAndDaysOverdue() throws Exception {
        dashboard(doctorA, "status", "UPCOMING")
                .andExpect(jsonPath("$.items[*].patientName", contains("Bela Synthetic")));
        dashboard(doctorA, "minDaysOverdue", "10")
                .andExpect(jsonPath("$.items[*].patientName", contains("Asha Synthetic")));
        dashboard(doctorA, "minDaysOverdue", "11").andExpect(jsonPath("$.totalItems").value(0));
    }

    @Test
    void sortsByAnyColumnInEitherDirection() throws Exception {
        dashboard(doctorA, "sort", "patient", "direction", "desc")
                .andExpect(jsonPath("$.items[0].patientName").value("Farah Synthetic"))
                .andExpect(jsonPath("$.items[5].patientName").value("Asha Synthetic"));
        dashboard(doctorA, "sort", "followUpDate", "direction", "asc")
                .andExpect(jsonPath("$.items[0].patientName").value("Deepa Synthetic"))
                // No follow-up date sorts last.
                .andExpect(jsonPath("$.items[5].patientName").value("Chitra Synthetic"));
        dashboard(doctorA, "sort", "lastVisit", "direction", "desc")
                .andExpect(jsonPath("$.items[0].patientName").value("Bela Synthetic"));
    }

    @Test
    void pagesThroughTheList() throws Exception {
        dashboard(doctorA, "sort", "patient", "direction", "asc", "size", "4")
                .andExpect(jsonPath("$.items", hasSize(4)))
                .andExpect(jsonPath("$.totalItems").value(6))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].patientName").value("Asha Synthetic"));
        dashboard(doctorA, "sort", "patient", "direction", "asc", "size", "4", "page", "1")
                .andExpect(jsonPath("$.items[*].patientName", contains("Esha Synthetic", "Farah Synthetic")))
                .andExpect(jsonPath("$.page").value(1));
    }

    @Test
    void refusesFiltersItDoesNotUnderstand() throws Exception {
        dashboard(doctorA, "sort", "phone; drop table patients").andExpect(status().isBadRequest());
        dashboard(doctorA, "direction", "sideways").andExpect(status().isBadRequest());
        dashboard(doctorA, "size", "0").andExpect(status().isBadRequest());
        dashboard(doctorA, "size", "101").andExpect(status().isBadRequest());
        dashboard(doctorA, "page", "-1").andExpect(status().isBadRequest());
        dashboard(doctorA, "category", "EVERYONE").andExpect(status().isBadRequest());
        dashboard(doctorA, "from", TODAY.toString(), "to", TODAY.minusDays(1).toString())
                .andExpect(status().isBadRequest());
    }

    // -- access --------------------------------------------------------------

    @Test
    void theFrontDeskCanReadItAndASignInIsRequired() throws Exception {
        dashboard(receptionistA).andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(6));
        mockMvc.perform(get(RECALLS)).andExpect(status().isUnauthorized());
    }

    @Test
    void eachClinicSeesOnlyItsOwnPatients() throws Exception {
        dashboard(doctorB).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].patientName", contains("Hema Synthetic")))
                .andExpect(jsonPath("$.summary.withFollowUp").value(1))
                .andExpect(jsonPath("$.summary.overdue").value(1))
                .andExpect(jsonPath("$.summary.doNotContact").value(0));

        dashboard(doctorA, "q", "Hema").andExpect(jsonPath("$.totalItems").value(0));
        // Asking for another clinic's doctor finds nothing rather than that clinic's patients.
        dashboard(doctorA, "doctorId", DOCTOR_B.toString()).andExpect(jsonPath("$.totalItems").value(0));
    }
}
