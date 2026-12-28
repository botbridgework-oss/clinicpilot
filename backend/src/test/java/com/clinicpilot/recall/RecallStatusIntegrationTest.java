package com.clinicpilot.recall;

import static com.clinicpilot.support.TestClockConfig.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import com.clinicpilot.support.IntegrationTestBase;

/**
 * Automatic overdue detection against the real PostgreSQL schema: what
 * status the background job gives a recall, how it follows the patient's
 * appointments, that it only writes what changed, that it works across
 * clinics, and that it sends nothing. The clock is frozen on {@code TODAY}.
 */
class RecallStatusIntegrationTest extends IntegrationTestBase {

    @Autowired
    private RecallJobs jobs;

    private UUID asha;
    private int tokens;

    @BeforeEach
    void arrange() {
        asha = patient(CLINIC_A, "P-000001", "Asha Synthetic", "+910000000111");
    }

    // -- arranging -----------------------------------------------------------

    private UUID patient(UUID clinic, String code, String name, String phone) {
        UUID id = UUID.randomUUID();
        ownerJdbc.update("""
                insert into patients (id, clinic_id, patient_code, full_name, phone, gender, whatsapp_opt_in,
                                      whatsapp_opt_in_at)
                values (?, ?, ?, ?, ?, 'FEMALE', true, now())
                """, id, clinic, code, name, phone);
        return id;
    }

    private UUID visit(UUID clinic, UUID patientId, UUID doctorId, LocalDate date, String status) {
        UUID id = UUID.randomUUID();
        switch (status) {
            case "COMPLETED" -> ownerJdbc.update("""
                    insert into appointments (id, clinic_id, patient_id, doctor_id, appointment_date, type, status,
                                              token_number, checked_in_at, started_at, completed_at)
                    values (?, ?, ?, ?, ?, 'WALK_IN', 'COMPLETED', ?, now(), now(), now())
                    """, id, clinic, patientId, doctorId, date, ++tokens);
            case "CANCELLED" -> ownerJdbc.update("""
                    insert into appointments (id, clinic_id, patient_id, doctor_id, appointment_date, slot_time,
                                              type, status, cancelled_at)
                    values (?, ?, ?, ?, ?, '10:00', 'SCHEDULED', 'CANCELLED', now())
                    """, id, clinic, patientId, doctorId, date);
            default -> ownerJdbc.update("""
                    insert into appointments (id, clinic_id, patient_id, doctor_id, appointment_date, slot_time,
                                              type, status)
                    values (?, ?, ?, ?, ?, '10:00', 'SCHEDULED', ?)
                    """, id, clinic, patientId, doctorId, date, status);
        }
        return id;
    }

    /** A recall asked for at a visit {@code askedDaysAgo} days ago. Starts with the column default. */
    private UUID recall(UUID clinic, UUID patientId, UUID doctorId, int askedDaysAgo, LocalDate followUpDate) {
        UUID appointment = visit(clinic, patientId, doctorId, TODAY.minusDays(askedDaysAgo), "COMPLETED");
        UUID id = UUID.randomUUID();
        ownerJdbc.update("""
                insert into patient_recalls (id, clinic_id, patient_id, doctor_id, appointment_id, follow_up_date,
                                             created_by, updated_by)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, clinic, patientId, doctorId, appointment, followUpDate, doctorId, doctorId);
        return id;
    }

    private String statusOf(UUID recallId) {
        return ownerJdbc.queryForObject("select status from patient_recalls where id = ?", String.class, recallId);
    }

    private Timestamp changedAt(UUID recallId) {
        return ownerJdbc.queryForObject("select status_changed_at from patient_recalls where id = ?",
                Timestamp.class, recallId);
    }

    // -- the rule ------------------------------------------------------------

    @Test
    void theJobSetsUpcomingDueTodayAndOverdueFromTheFollowUpDate() {
        UUID upcoming = recall(CLINIC_A, asha, DOCTOR_A, 5, TODAY.plusDays(1));
        UUID dueToday = recall(CLINIC_A, patient(CLINIC_A, "P-000002", "Bela Synthetic", "+910000000112"),
                DOCTOR_A, 7, TODAY);
        UUID overdue = recall(CLINIC_A, patient(CLINIC_A, "P-000003", "Chitra Synthetic", "+910000000113"),
                DOCTOR_A, 30, TODAY.minusDays(1));

        assertThat(jobs.refreshStatuses()).isEqualTo(2);   // the upcoming one was already right

        assertThat(statusOf(upcoming)).isEqualTo("UPCOMING");
        assertThat(statusOf(dueToday)).isEqualTo("DUE_TODAY");
        assertThat(statusOf(overdue)).isEqualTo("OVERDUE");
    }

    @Test
    void anAppointmentAfterTheVisitMakesItBookedAndACompletedOneMakesItCompleted() {
        UUID recall = recall(CLINIC_A, asha, DOCTOR_A, 30, TODAY.minusDays(3));
        jobs.refreshStatuses();
        assertThat(statusOf(recall)).isEqualTo("OVERDUE");

        UUID booking = visit(CLINIC_A, asha, DOCTOR_A, TODAY.plusDays(2), "BOOKED");
        jobs.refreshStatuses();
        assertThat(statusOf(recall)).isEqualTo("BOOKED");

        // The patient arrives and is seen.
        ownerJdbc.update("""
                update appointments
                set status = 'COMPLETED', appointment_date = ?, token_number = 99, checked_in_at = now(),
                    started_at = now(), completed_at = now()
                where id = ?
                """, TODAY, booking);
        jobs.refreshStatuses();
        assertThat(statusOf(recall)).isEqualTo("COMPLETED");
    }

    @Test
    void aCancelledOrMissedAppointmentDoesNotCountAndTheRecallGoesBackToOverdue() {
        UUID recall = recall(CLINIC_A, asha, DOCTOR_A, 30, TODAY.minusDays(3));
        UUID booking = visit(CLINIC_A, asha, DOCTOR_A, TODAY.plusDays(2), "BOOKED");
        visit(CLINIC_A, asha, DOCTOR_A, TODAY.minusDays(1), "NO_SHOW");
        visit(CLINIC_A, asha, DOCTOR_A, TODAY.plusDays(5), "CANCELLED");
        jobs.refreshStatuses();
        assertThat(statusOf(recall)).isEqualTo("BOOKED");

        ownerJdbc.update("update appointments set status = 'CANCELLED', cancelled_at = now() where id = ?", booking);
        jobs.refreshStatuses();

        assertThat(statusOf(recall)).isEqualTo("OVERDUE");
    }

    @Test
    void visitsBeforeOrOnTheDayTheFollowUpWasAskedForDoNotCount() {
        UUID recall = recall(CLINIC_A, asha, DOCTOR_A, 10, TODAY.minusDays(2));
        visit(CLINIC_A, asha, DOCTOR_A, TODAY.minusDays(20), "COMPLETED");
        visit(CLINIC_A, asha, DOCTOR_A2, TODAY.minusDays(10), "COMPLETED");

        jobs.refreshStatuses();

        assertThat(statusOf(recall)).isEqualTo("OVERDUE");
    }

    @Test
    void anotherPatientsAppointmentsDoNotAffectTheRecall() {
        UUID recall = recall(CLINIC_A, asha, DOCTOR_A, 30, TODAY.minusDays(3));
        UUID bela = patient(CLINIC_A, "P-000002", "Bela Synthetic", "+910000000112");
        visit(CLINIC_A, bela, DOCTOR_A, TODAY.plusDays(2), "BOOKED");

        jobs.refreshStatuses();

        assertThat(statusOf(recall)).isEqualTo("OVERDUE");
    }

    // -- the job -------------------------------------------------------------

    @Test
    void aSecondRunChangesNothingAndLeavesTheChangeTimeAlone() {
        UUID recall = recall(CLINIC_A, asha, DOCTOR_A, 30, TODAY.minusDays(3));
        assertThat(jobs.refreshStatuses()).isEqualTo(1);
        Timestamp firstChange = changedAt(recall);

        assertThat(jobs.refreshStatuses()).isZero();

        assertThat(changedAt(recall)).isEqualTo(firstChange);
        assertThat(ownerJdbc.queryForList("select recall_clinics_with_stale_status(?)", UUID.class,
                java.sql.Date.valueOf(TODAY))).isEmpty();
    }

    @Test
    void oneRunCoversEveryClinicAndKeepsThemApart() {
        UUID recallA = recall(CLINIC_A, asha, DOCTOR_A, 30, TODAY.minusDays(3));
        UUID hema = patient(CLINIC_B, "P-000001", "Hema Synthetic", "+910000000211");
        UUID recallB = recall(CLINIC_B, hema, DOCTOR_B, 30, TODAY);
        // A booking in clinic B must not make clinic A's patient look booked.
        visit(CLINIC_B, hema, DOCTOR_B, TODAY.plusDays(2), "BOOKED");

        assertThat(ownerJdbc.queryForList("select recall_clinics_with_stale_status(?)", UUID.class,
                java.sql.Date.valueOf(TODAY))).containsExactlyInAnyOrder(CLINIC_A, CLINIC_B);

        assertThat(jobs.refreshStatuses()).isEqualTo(2);

        assertThat(statusOf(recallA)).isEqualTo("OVERDUE");
        assertThat(statusOf(recallB)).isEqualTo("BOOKED");
    }

    @Test
    void withWhatsAppDisabledTheJobQueuesAndSendsNoMessages() {
        recall(CLINIC_A, asha, DOCTOR_A, 30, TODAY.minusDays(3));
        recall(CLINIC_A, patient(CLINIC_A, "P-000002", "Bela Synthetic", "+910000000112"), DOCTOR_A, 7, TODAY);

        jobs.refreshStatuses();
        // WhatsApp is disabled in this test class: reminder planning does nothing at all.
        assertThat(jobs.syncReminders()).isEqualTo(new RecallReminderService.Result(0, 0));

        assertThat(ownerJdbc.queryForObject("select count(*) from notifications", Integer.class)).isZero();
    }

    // -- without waiting for the job -----------------------------------------

    @Test
    void aFollowUpSavedThroughTheAppHasItsStatusStraightAway() throws Exception {
        for (int weekday = 1; weekday <= 7; weekday++) {
            ownerJdbc.update("""
                    insert into doctor_schedules (clinic_id, doctor_id, weekday, start_time, end_time, slot_minutes)
                    values (?, ?, ?, '09:00', '13:00', 15)
                    """, CLINIC_A, DOCTOR_A, weekday);
        }
        String doctor = tokenFor(DOCTOR_A_PHONE);
        Map<String, Object> booking = new LinkedHashMap<>();
        booking.put("patientId", asha.toString());
        booking.put("doctorId", DOCTOR_A.toString());
        booking.put("type", "SCHEDULED");
        booking.put("appointmentDate", TODAY.toString());
        booking.put("slotTime", "10:15");
        String visit = json(mockMvc.perform(post("/api/v1/appointments")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(booking)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        for (String action : List.of("check-in", "start")) {
            mockMvc.perform(post("/api/v1/appointments/" + visit + "/" + action)
                    .header(HttpHeaders.AUTHORIZATION, bearer(doctor))).andExpect(status().isOk());
        }

        mockMvc.perform(post("/api/v1/appointments/" + visit + "/complete")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"followUpDate\":\"" + TODAY.plusDays(7) + "\"}"))
                .andExpect(status().isOk());
        assertThat(ownerJdbc.queryForObject(
                "select status from patient_recalls where appointment_id = ?::uuid", String.class, visit))
                .isEqualTo("UPCOMING");

        // Moving it is reflected at once as well: the patient is then booked for a later day.
        ownerJdbc.update("""
                insert into appointments (clinic_id, patient_id, doctor_id, appointment_date, slot_time, type, status)
                values (?, ?, ?, ?, '10:00', 'SCHEDULED', 'BOOKED')
                """, CLINIC_A, asha, DOCTOR_A, TODAY.plusDays(3));
        mockMvc.perform(put("/api/v1/appointments/" + visit + "/follow-up")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"required\":true,\"followUpDate\":\"" + TODAY.plusDays(10) + "\"}"))
                .andExpect(status().isOk());
        assertThat(ownerJdbc.queryForObject(
                "select status from patient_recalls where appointment_id = ?::uuid", String.class, visit))
                .isEqualTo("BOOKED");
    }
}
