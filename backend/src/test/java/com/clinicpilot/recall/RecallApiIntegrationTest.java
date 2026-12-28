package com.clinicpilot.recall;

import static com.clinicpilot.support.TestClockConfig.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.clinicpilot.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Recording a follow-up when a consultation ends, against the real
 * PostgreSQL schema: when a recall is and is not created, what it holds,
 * editing, one recall per consultation, validation, who may change it and
 * clinic isolation. The clock is frozen at 10:00 on {@code TODAY}.
 */
class RecallApiIntegrationTest extends IntegrationTestBase {

    private static final LocalDate IN_A_WEEK = TODAY.plusDays(7);
    private static final LocalDate IN_TWO_WEEKS = TODAY.plusDays(14);

    private String doctorA;
    private String doctorA2;
    private String receptionistA;
    private String doctorB;

    private String asha;
    private String visit;   // Asha with doctor A today, in consultation

    @BeforeEach
    void arrange() throws Exception {
        for (int weekday = 1; weekday <= 7; weekday++) {
            insertSession(CLINIC_A, DOCTOR_A, weekday);
            insertSession(CLINIC_B, DOCTOR_B, weekday);
        }
        ownerJdbc.update("update users set registration_no = 'SYN-MH-0001' where id = ?", DOCTOR_A);

        doctorA = tokenFor(DOCTOR_A_PHONE);
        doctorA2 = tokenFor(DOCTOR_A2_PHONE);
        receptionistA = tokenFor(RECEPTIONIST_A_PHONE);
        doctorB = tokenFor(DOCTOR_B_PHONE);

        asha = registerPatient(receptionistA, "Asha Synthetic", "0000000111");
        visit = book(receptionistA, asha, DOCTOR_A, "10:15");
        act(receptionistA, visit, "check-in");
        act(doctorA, visit, "start");
    }

    // -- helpers -------------------------------------------------------------

    private void insertSession(UUID clinicId, UUID doctorId, int weekday) {
        ownerJdbc.update("""
                insert into doctor_schedules (clinic_id, doctor_id, weekday, start_time, end_time, slot_minutes)
                values (?, ?, ?, '09:00', '13:00', 15)
                """, clinicId, doctorId, weekday);
    }

    private String registerPatient(String token, String name, String phone) throws Exception {
        return json(mockMvc.perform(post("/api/v1/patients")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", name, "phone", phone, "gender", "FEMALE", "dateOfBirth", "1990-05-17"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private String book(String token, String patientId, UUID doctorId, String time) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("patientId", patientId);
        body.put("doctorId", doctorId.toString());
        body.put("type", "SCHEDULED");
        body.put("appointmentDate", TODAY.toString());
        body.put("slotTime", time);
        return json(mockMvc.perform(post("/api/v1/appointments")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private void act(String token, String appointmentId, String action) throws Exception {
        mockMvc.perform(post("/api/v1/appointments/" + appointmentId + "/" + action)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());
    }

    /** Completes the visit from the "Complete visit" dialog. A null date means no follow-up. */
    private ResultActions complete(String token, String appointmentId, LocalDate followUpDate, String instructions,
                                   Integer reminderDaysBefore) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        if (followUpDate != null) {
            body.put("followUpDate", followUpDate.toString());
            body.put("followUpInstructions", instructions);
            body.put("reminderDaysBefore", reminderDaysBefore);
        }
        return mockMvc.perform(post("/api/v1/appointments/" + appointmentId + "/complete")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private static Map<String, Object> followUp(boolean required, LocalDate date, String instructions,
                                                Integer reminderDaysBefore) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("required", required);
        body.put("followUpDate", date == null ? null : date.toString());
        body.put("instructions", instructions);
        body.put("reminderDaysBefore", reminderDaysBefore);
        return body;
    }

    private ResultActions edit(String token, String appointmentId, Map<String, Object> body) throws Exception {
        return mockMvc.perform(put("/api/v1/appointments/" + appointmentId + "/follow-up")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions read(String token, String appointmentId) throws Exception {
        return mockMvc.perform(get("/api/v1/appointments/" + appointmentId + "/follow-up")
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    /** Writes and signs a prescription for the visit, which also completes it. */
    private void signPrescription(LocalDate followUpDate, String instructions, Integer reminderDays)
            throws Exception {
        String id = json(mockMvc.perform(post("/api/v1/prescriptions")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"appointmentId\":\"" + visit + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", 0);
        body.put("vitals", Map.of());
        body.put("diagnosis", "Synthetic diagnosis");
        body.put("advice", "Rest.");
        body.put("followUpDate", followUpDate == null ? null : followUpDate.toString());
        body.put("followUpInstructions", instructions);
        body.put("followUpReminderDays", reminderDays);
        body.put("items", List.of());
        JsonNode saved = json(mockMvc.perform(put("/api/v1/prescriptions/" + id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        mockMvc.perform(post("/api/v1/prescriptions/" + id + "/sign")
                        .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":" + saved.get("version").asLong() + "}"))
                .andExpect(status().isOk());
    }

    private int recallCount(String appointmentId) {
        return ownerJdbc.queryForObject("select count(*) from patient_recalls where appointment_id = ?::uuid",
                Integer.class, appointmentId);
    }

    private Map<String, Object> recallRow(String appointmentId) {
        return ownerJdbc.queryForMap("select * from patient_recalls where appointment_id = ?::uuid", appointmentId);
    }

    // -- creating ------------------------------------------------------------

    @Nested
    class WhenTheConsultationEnds {

        @Test
        void noFollowUpCreatesNoRecall() throws Exception {
            complete(doctorA, visit, null, null, null).andExpect(status().isOk());

            assertThat(recallCount(visit)).isZero();
            read(doctorA, visit).andExpect(status().isOk())
                    .andExpect(jsonPath("$.required").value(false))
                    .andExpect(jsonPath("$.followUpDate").doesNotExist());
        }

        @Test
        void aFollowUpCreatesARecallForThatClinicPatientDoctorAndVisit() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, "  Bring the blood test report.  ", 2).andExpect(status().isOk());

            Map<String, Object> row = recallRow(visit);
            assertThat(row.get("clinic_id")).isEqualTo(CLINIC_A);
            assertThat(row.get("patient_id")).isEqualTo(UUID.fromString(asha));
            assertThat(row.get("doctor_id")).isEqualTo(DOCTOR_A);
            assertThat(row.get("appointment_id")).isEqualTo(UUID.fromString(visit));
            assertThat(row.get("follow_up_date")).hasToString(IN_A_WEEK.toString());
            assertThat(row.get("instructions")).isEqualTo("Bring the blood test report.");
            assertThat(row.get("reminder_days_before")).isEqualTo(2);
            assertThat(row.get("created_by")).isEqualTo(DOCTOR_A);
            assertThat(row.get("created_at")).isNotNull();
            assertThat(row.get("updated_at")).isNotNull();

            read(receptionistA, visit).andExpect(status().isOk())
                    .andExpect(jsonPath("$.required").value(true))
                    .andExpect(jsonPath("$.followUpDate").value(IN_A_WEEK.toString()))
                    .andExpect(jsonPath("$.instructions").value("Bring the blood test report."))
                    .andExpect(jsonPath("$.reminderDaysBefore").value(2))
                    .andExpect(jsonPath("$.createdAt").exists())
                    .andExpect(jsonPath("$.updatedAt").exists())
                    .andExpect(jsonPath("$.canEdit").value(false));
        }

        @Test
        void theReminderDefaultsToTheDayBeforeAndInstructionsAreOptional() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, null, null).andExpect(status().isOk());

            Map<String, Object> row = recallRow(visit);
            assertThat(row.get("instructions")).isNull();
            assertThat(row.get("reminder_days_before")).isEqualTo(1);
        }

        @Test
        void signingAPrescriptionWithAFollowUpCreatesTheRecall() throws Exception {
            signPrescription(IN_TWO_WEEKS, "Come fasting.", 0);

            Map<String, Object> row = recallRow(visit);
            assertThat(row.get("follow_up_date")).hasToString(IN_TWO_WEEKS.toString());
            assertThat(row.get("instructions")).isEqualTo("Come fasting.");
            assertThat(row.get("reminder_days_before")).isEqualTo(0);
            assertThat(row.get("doctor_id")).isEqualTo(DOCTOR_A);
        }

        @Test
        void signingAPrescriptionWithoutAFollowUpCreatesNoRecall() throws Exception {
            signPrescription(null, "Ignored without a date", 2);

            assertThat(recallCount(visit)).isZero();
            assertThat(ownerJdbc.queryForObject(
                    "select follow_up_instructions from prescriptions where appointment_id = ?::uuid",
                    String.class, visit)).isNull();
        }

        @Test
        void creatingARecallIsRecordedInTheAuditLog() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, "Bring reports", 1).andExpect(status().isOk());

            assertThat(ownerJdbc.queryForObject("""
                    select count(*) from audit_logs
                    where action = 'RECALL_CREATED' and entity_type = 'PATIENT_RECALL' and user_id = ?
                    """, Integer.class, DOCTOR_A)).isEqualTo(1);
        }
    }

    // -- editing -------------------------------------------------------------

    @Nested
    class Editing {

        @Test
        void changingAFollowUpUpdatesTheExistingRecall() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, "Bring reports", 1).andExpect(status().isOk());
            Object recallId = recallRow(visit).get("id");

            edit(doctorA, visit, followUp(true, IN_TWO_WEEKS, "Bring reports and the old prescription", 0))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.required").value(true))
                    .andExpect(jsonPath("$.recallId").value(recallId.toString()))
                    .andExpect(jsonPath("$.followUpDate").value(IN_TWO_WEEKS.toString()))
                    .andExpect(jsonPath("$.reminderDaysBefore").value(0))
                    .andExpect(jsonPath("$.canEdit").value(true));

            assertThat(recallCount(visit)).isEqualTo(1);
            Map<String, Object> row = recallRow(visit);
            assertThat(row.get("id")).isEqualTo(recallId);
            assertThat(row.get("follow_up_date")).hasToString(IN_TWO_WEEKS.toString());
            assertThat(row.get("instructions")).isEqualTo("Bring reports and the old prescription");
            assertThat(row.get("reminder_days_before")).isEqualTo(0);
            assertThat(row.get("updated_by")).isEqualTo(DOCTOR_A);
            assertThat(ownerJdbc.queryForObject("select updated_at >= created_at from patient_recalls where id = ?",
                    Boolean.class, recallId)).isTrue();
            // The visit shows the same date.
            assertThat(ownerJdbc.queryForObject("select follow_up_date from appointments where id = ?::uuid",
                    LocalDate.class, visit)).isEqualTo(IN_TWO_WEEKS);
        }

        @Test
        void aFollowUpCanBeAddedToAVisitCompletedWithoutOne() throws Exception {
            complete(doctorA, visit, null, null, null).andExpect(status().isOk());

            edit(doctorA, visit, followUp(true, IN_A_WEEK, null, 1)).andExpect(status().isOk());

            assertThat(recallCount(visit)).isEqualTo(1);
        }

        @Test
        void withdrawingTheFollowUpRemovesTheRecall() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, "Bring reports", 1).andExpect(status().isOk());

            edit(doctorA, visit, followUp(false, null, null, null))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.required").value(false));

            assertThat(recallCount(visit)).isZero();
            assertThat(ownerJdbc.queryForObject("select follow_up_date from appointments where id = ?::uuid",
                    LocalDate.class, visit)).isNull();
        }

        @Test
        void anotherDoctorOfTheClinicMayEditButTheFrontDeskMayNot() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, null, 1).andExpect(status().isOk());

            edit(receptionistA, visit, followUp(true, IN_TWO_WEEKS, null, 1)).andExpect(status().isForbidden());
            assertThat(recallRow(visit).get("follow_up_date")).hasToString(IN_A_WEEK.toString());

            edit(doctorA2, visit, followUp(true, IN_TWO_WEEKS, null, 1)).andExpect(status().isOk());
            assertThat(recallRow(visit).get("follow_up_date")).hasToString(IN_TWO_WEEKS.toString());
        }

        @Test
        void aVisitThatIsNotCompletedCannotBeGivenAFollowUpThisWay() throws Exception {
            edit(doctorA, visit, followUp(true, IN_A_WEEK, null, 1))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value(RecallService.VISIT_NOT_COMPLETED));
            assertThat(recallCount(visit)).isZero();
        }

        @Test
        void everyEndpointRequiresAToken() throws Exception {
            mockMvc.perform(get("/api/v1/appointments/" + visit + "/follow-up")).andExpect(status().isUnauthorized());
            mockMvc.perform(put("/api/v1/appointments/" + visit + "/follow-up")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"required\":false}"))
                    .andExpect(status().isUnauthorized());
        }
    }

    // -- one recall per consultation -------------------------------------------

    @Nested
    class Duplicates {

        @Test
        void completingByHandAndThenSigningAPrescriptionLeavesOneRecall() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, "From the dialog", 1).andExpect(status().isOk());

            signPrescription(IN_TWO_WEEKS, "From the prescription", 2);

            assertThat(recallCount(visit)).isEqualTo(1);
            Map<String, Object> row = recallRow(visit);
            assertThat(row.get("follow_up_date")).hasToString(IN_TWO_WEEKS.toString());
            assertThat(row.get("instructions")).isEqualTo("From the prescription");
        }

        @Test
        void savingTheSameFollowUpAgainCreatesNothingNew() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, "Bring reports", 1).andExpect(status().isOk());

            edit(doctorA, visit, followUp(true, IN_A_WEEK, "Bring reports", 1)).andExpect(status().isOk());
            edit(doctorA, visit, followUp(true, IN_A_WEEK, "Bring reports", 1)).andExpect(status().isOk());

            assertThat(recallCount(visit)).isEqualTo(1);
        }

        @Test
        void theDatabaseItselfRefusesASecondRecallForTheSameConsultation() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, null, 1).andExpect(status().isOk());

            assertThatThrownBy(() -> ownerJdbc.update("""
                    insert into patient_recalls (clinic_id, patient_id, doctor_id, appointment_id, follow_up_date,
                                                 created_by, updated_by)
                    values (?, ?::uuid, ?, ?::uuid, ?, ?, ?)
                    """, CLINIC_A, asha, DOCTOR_A, visit, IN_TWO_WEEKS, DOCTOR_A, DOCTOR_A))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("patient_recalls_one_per_appointment");
        }
    }

    // -- validation ----------------------------------------------------------

    @Nested
    class Validation {

        @Test
        void theFollowUpDateMustBeInTheFutureAndWithinAYear() throws Exception {
            complete(doctorA, visit, TODAY, null, 1).andExpect(status().isBadRequest());
            complete(doctorA, visit, TODAY.minusDays(1), null, 1).andExpect(status().isBadRequest());
            complete(doctorA, visit, TODAY.plusDays(366), null, 1).andExpect(status().isBadRequest());
            assertThat(recallCount(visit)).isZero();

            complete(doctorA, visit, IN_A_WEEK, null, 1).andExpect(status().isOk());
            edit(doctorA, visit, followUp(true, TODAY, null, 1)).andExpect(status().isBadRequest());
            edit(doctorA, visit, followUp(true, TODAY.plusDays(366), null, 1)).andExpect(status().isBadRequest());
            assertThat(recallRow(visit).get("follow_up_date")).hasToString(IN_A_WEEK.toString());
        }

        @Test
        void aRequiredFollowUpNeedsADate() throws Exception {
            complete(doctorA, visit, null, null, null).andExpect(status().isOk());

            edit(doctorA, visit, followUp(true, null, "No date given", 1)).andExpect(status().isBadRequest());
            mockMvc.perform(put("/api/v1/appointments/" + visit + "/follow-up")
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest());
            assertThat(recallCount(visit)).isZero();
        }

        @Test
        void theReminderChoiceAndInstructionLengthAreChecked() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, null, 3).andExpect(status().isBadRequest());
            complete(doctorA, visit, IN_A_WEEK, "x".repeat(501), 1).andExpect(status().isBadRequest());
            assertThat(recallCount(visit)).isZero();

            complete(doctorA, visit, IN_A_WEEK, "x".repeat(500), 0).andExpect(status().isOk());
            edit(doctorA, visit, followUp(true, IN_A_WEEK, null, -1)).andExpect(status().isBadRequest());
            edit(doctorA, visit, followUp(true, IN_A_WEEK, "x".repeat(501), 1)).andExpect(status().isBadRequest());
        }
    }

    // -- clinic isolation ----------------------------------------------------

    @Nested
    class ClinicIsolation {

        @Test
        void anotherClinicCannotReadOrChangeAFollowUp() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, "Bring reports", 1).andExpect(status().isOk());

            read(doctorB, visit).andExpect(status().isNotFound());
            edit(doctorB, visit, followUp(true, IN_TWO_WEEKS, "Changed by another clinic", 0))
                    .andExpect(status().isNotFound());
            edit(doctorB, visit, followUp(false, null, null, null)).andExpect(status().isNotFound());

            Map<String, Object> row = recallRow(visit);
            assertThat(row.get("follow_up_date")).hasToString(IN_A_WEEK.toString());
            assertThat(row.get("instructions")).isEqualTo("Bring reports");
        }

        @Test
        void eachClinicsRecallsCarryItsOwnClinicId() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, null, 1).andExpect(status().isOk());

            String receptionistLessClinicPatient = registerPatient(doctorB, "Bela Synthetic", "0000000222");
            String visitB = book(doctorB, receptionistLessClinicPatient, DOCTOR_B, "10:30");
            act(doctorB, visitB, "check-in");
            act(doctorB, visitB, "start");
            complete(doctorB, visitB, IN_TWO_WEEKS, null, 2).andExpect(status().isOk());

            assertThat(recallRow(visit).get("clinic_id")).isEqualTo(CLINIC_A);
            assertThat(recallRow(visitB).get("clinic_id")).isEqualTo(CLINIC_B);
            read(doctorA, visitB).andExpect(status().isNotFound());
        }

        @Test
        void theRecallTableIsCoveredByTheTenantIsolationPolicy() throws Exception {
            complete(doctorA, visit, IN_A_WEEK, null, 1).andExpect(status().isOk());

            assertThat(ownerJdbc.queryForObject(
                    "select relrowsecurity from pg_class where relname = 'patient_recalls'", Boolean.class)).isTrue();
            assertThat(ownerJdbc.queryForObject("""
                    select count(*) from pg_policies
                    where tablename = 'patient_recalls' and policyname = 'tenant_isolation'
                    """, Integer.class)).isEqualTo(1);
        }
    }
}
