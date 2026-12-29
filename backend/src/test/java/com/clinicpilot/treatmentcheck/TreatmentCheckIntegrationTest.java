package com.clinicpilot.treatmentcheck;

import static com.clinicpilot.support.TestClockConfig.NOW;
import static com.clinicpilot.support.TestClockConfig.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.clinicpilot.notification.NotificationJobs;
import com.clinicpilot.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * The "did you get better?" check end to end against the real PostgreSQL
 * schema, with simulated WhatsApp. The clock is frozen at 10:00 on
 * {@code TODAY}. All patients and medicines are synthetic.
 */
@TestPropertySource(properties = {
        "clinicpilot.whatsapp.provider=mock",
        "clinicpilot.whatsapp.poll-interval=1h",
        "clinicpilot.recalls.status-refresh-initial-delay=1h",
        "clinicpilot.recalls.status-refresh-interval=1h"})
class TreatmentCheckIntegrationTest extends IntegrationTestBase {

    private static final String DESK = "/api/v1/treatment-checks";
    private static final String PUBLIC = "/api/v1/public/treatment-checks/";

    @Autowired
    private NotificationJobs jobs;

    private String doctorA;
    private String receptionistA;
    private String doctorB;
    private String asha;

    @BeforeEach
    void arrange() throws Exception {
        for (int weekday = 1; weekday <= 7; weekday++) {
            ownerJdbc.update("""
                    insert into doctor_schedules (clinic_id, doctor_id, weekday, start_time, end_time, slot_minutes)
                    values (?, ?, ?, '09:00', '13:00', 15)
                    """, CLINIC_A, DOCTOR_A, weekday);
        }
        ownerJdbc.update("update users set registration_no = 'SYN-MH-0001' where id = ?", DOCTOR_A);
        doctorA = tokenFor(DOCTOR_A_PHONE);
        receptionistA = tokenFor(RECEPTIONIST_A_PHONE);
        doctorB = tokenFor(DOCTOR_B_PHONE);
        asha = patient("Asha Synthetic", "0000000111", true);
        switchTo(doctorA, true).andExpect(status().isOk());
    }

    // -- helpers -------------------------------------------------------------

    private ResultActions call(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, bearer(token));
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
        }
        return mockMvc.perform(request);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json(result.andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions switchTo(String token, boolean enabled) throws Exception {
        return call(put(DESK + "/setting"), token, Map.of("enabled", enabled));
    }

    private String patient(String name, String phone, boolean optIn) throws Exception {
        return body(call(post("/api/v1/patients"), receptionistA,
                Map.of("fullName", name, "phone", phone, "gender", "OTHER", "whatsappOptIn", optIn))).get("id").asText();
    }

    private String book(String patientId, LocalDate date, String time) throws Exception {
        return body(call(post("/api/v1/appointments"), receptionistA, Map.of("patientId", patientId,
                "doctorId", DOCTOR_A.toString(), "type", "SCHEDULED", "appointmentDate", date.toString(),
                "slotTime", time))).get("id").asText();
    }

    /** A visit today with a signed prescription. Returns the visit's id. */
    private String signedVisit(String patientId, String time, String duration, LocalDate followUp) throws Exception {
        String visit = book(patientId, TODAY, time);
        call(post("/api/v1/appointments/" + visit + "/check-in"), receptionistA, null).andExpect(status().isOk());
        JsonNode draft = body(call(post("/api/v1/prescriptions"), doctorA, Map.of("appointmentId", visit)));
        String path = "/api/v1/prescriptions/" + draft.get("id").asText();
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("version", draft.get("version").asLong());
        content.put("diagnosis", "Synthetic diagnosis");
        content.put("followUpDate", followUp == null ? null : followUp.toString());
        content.put("items", List.of(Map.of("medicineName", "Synthetic medicine", "dosage", "1 tablet",
                "frequency", "1-0-1", "duration", duration)));
        JsonNode saved = body(call(put(path), doctorA, content));
        call(post(path + "/sign"), doctorA, new HashMap<>(Map.of("version", saved.get("version").asLong())))
                .andExpect(status().isOk());
        return visit;
    }

    private List<Map<String, Object>> questions(String visit) {
        return ownerJdbc.queryForList("""
                select status, scheduled_at, template_name, template_params ->> 2 as token,
                       template_params::text as params
                from notifications where appointment_id = ?::uuid and type = 'TREATMENT_CHECK' order by created_at
                """, visit);
    }

    /** Lets the question go out and returns the token in it. */
    private String asked(String visit) {
        ownerJdbc.update("update notifications set scheduled_at = ? where appointment_id = ?::uuid "
                + "and type = 'TREATMENT_CHECK'", Timestamp.from(NOW.toInstant()), visit);
        jobs.runOnce();
        assertThat(questions(visit).get(0).get("status")).isIn("SENT", "DELIVERED");
        return (String) questions(visit).get(0).get("token");
    }

    private ResultActions answer(String token, String answer) throws Exception {
        return call(post(PUBLIC + token), null, Map.of("answer", answer));
    }

    // -- asking --------------------------------------------------------------

    @Test
    void asksAtTenOnTheDayAfterTheCourseEndsAndSaysNothingMedical() throws Exception {
        String visit = signedVisit(asha, "10:15", "5 days", null);

        assertThat(questions(visit)).singleElement().satisfies(question -> {
            assertThat(question.get("status")).isEqualTo("PENDING");
            assertThat(question.get("template_name")).isEqualTo("treatment_check");
            assertThat(((Timestamp) question.get("scheduled_at")).toInstant())
                    .isEqualTo(TODAY.plusDays(5).atTime(10, 0).atZone(java.time.ZoneId.of("Asia/Kolkata")).toInstant());
            assertThat((String) question.get("params")).contains("Asha Synthetic", "Synthetic Clinic A")
                    .doesNotContain("medicine", "diagnosis");
        });
        // Only the hash of the link is kept with the answer.
        assertThat(ownerJdbc.queryForObject("select token_hash from treatment_checks", String.class))
                .isNotEqualTo(questions(visit).get(0).get("token"));
    }

    @Test
    void asksNobodyWhenThereIsNoReasonTo() throws Exception {
        String ravi = patient("Ravi Synthetic", "0000000112", false);
        assertThat(questions(signedVisit(ravi, "10:15", "5 days", null))).as("no consent").isEmpty();
        assertThat(questions(signedVisit(asha, "10:30", "1 month", null))).as("long course").isEmpty();
        assertThat(questions(signedVisit(asha, "10:45", "5 days", TODAY.plusDays(6)))).as("due back").isEmpty();
        assertThat(questions(signedVisit(asha, "11:00", "5 days", TODAY.plusDays(20)))).as("due much later").hasSize(1);

        switchTo(doctorA, false).andExpect(status().isOk());
        String chitra = patient("Chitra Synthetic", "0000000113", true);
        assertThat(questions(signedVisit(chitra, "11:15", "5 days", null))).as("switched off").isEmpty();
    }

    @Test
    void withdrawsTheQuestionWhenThePatientBooksToComeBackSooner() throws Exception {
        String visit = signedVisit(asha, "10:15", "5 days", null);
        book(asha, TODAY.plusDays(20), "10:00");
        assertThat(questions(visit).get(0).get("status")).isEqualTo("PENDING");

        book(asha, TODAY.plusDays(3), "10:00");
        assertThat(questions(visit).get(0).get("status")).isEqualTo("CANCELLED");
    }

    @Test
    void onlyTheOwnerSwitchesItAndSwitchingOffWithdrawsWhatIsWaiting() throws Exception {
        String visit = signedVisit(asha, "10:15", "5 days", null);
        switchTo(receptionistA, false).andExpect(status().isForbidden());
        switchTo(tokenFor(DOCTOR_A2_PHONE), false).andExpect(status().isForbidden());

        switchTo(doctorA, false).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        assertThat(questions(visit).get(0).get("status")).isEqualTo("CANCELLED");
    }

    // -- answering -----------------------------------------------------------

    @Test
    void takesOneAnswerWithoutASignInAndNeverShowsWhoThePatientIs() throws Exception {
        String token = asked(signedVisit(asha, "10:15", "5 days", null));

        String page = call(get(PUBLIC + token), null, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.clinicName").value("Synthetic Clinic A"))
                .andExpect(jsonPath("$.open").value(true))
                .andExpect(jsonPath("$.bookingToken").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(page).doesNotContain("Asha", "0000000111", "medicine", "diagnosis");

        answer(token, "WORSE").andExpect(status().isOk()).andExpect(jsonPath("$.answer").value("WORSE"))
                .andExpect(jsonPath("$.open").value(false));
        answer(token, "BETTER").andExpect(status().isOk()).andExpect(jsonPath("$.answer").value("WORSE"));
        assertThat(ownerJdbc.queryForObject(
                "select count(*) from audit_logs where action = 'TREATMENT_CHECK_ANSWERED'", Integer.class)).isEqualTo(1);
    }

    @Test
    void refusesUnknownLinksBadAnswersAndLateOnes() throws Exception {
        call(get(PUBLIC + "not-a-real-token"), null, null).andExpect(status().isNotFound());
        answer("not-a-real-token", "WORSE").andExpect(status().isNotFound());

        String token = asked(signedVisit(asha, "10:15", "5 days", null));
        answer(token, "DIZZY").andExpect(status().isBadRequest());
        call(post(PUBLIC + token), null, Map.of()).andExpect(status().isBadRequest());

        ownerJdbc.update("update treatment_checks set ask_on = ?", java.sql.Date.valueOf(TODAY.minusDays(31)));
        answer(token, "WORSE").andExpect(status().isOk()).andExpect(jsonPath("$.answer").doesNotExist())
                .andExpect(jsonPath("$.open").value(false));
    }

    // -- following up --------------------------------------------------------

    @Test
    void listsWorseFirstUntilSomeoneHasFollowedUp() throws Exception {
        String ravi = patient("Ravi Synthetic", "0000000112", true);
        String chitra = patient("Chitra Synthetic", "0000000113", true);
        answer(asked(signedVisit(asha, "10:15", "5 days", null)), "SAME");
        answer(asked(signedVisit(ravi, "10:30", "5 days", null)), "WORSE");
        answer(asked(signedVisit(chitra, "10:45", "5 days", null)), "BETTER");

        JsonNode desk = body(call(get(DESK), receptionistA, null)
                .andExpect(jsonPath("$.counts.asked").value(3)).andExpect(jsonPath("$.counts.better").value(1))
                .andExpect(jsonPath("$.counts.same").value(1)).andExpect(jsonPath("$.counts.worse").value(1))
                .andExpect(jsonPath("$.attention.length()").value(2))
                .andExpect(jsonPath("$.attention[0].patientName").value("Ravi Synthetic"))
                .andExpect(jsonPath("$.attention[0].answer").value("WORSE")));
        String first = desk.get("attention").get(0).get("id").asText();

        call(post(DESK + "/" + first + "/handled"), receptionistA, null).andExpect(status().isNoContent());
        call(post(DESK + "/" + first + "/handled"), receptionistA, null).andExpect(status().isNoContent());
        call(get(DESK), doctorA, null).andExpect(jsonPath("$.attention.length()").value(1))
                .andExpect(jsonPath("$.counts.worse").value(1));
    }

    @Test
    void anotherClinicSeesAndChangesNothing() throws Exception {
        answer(asked(signedVisit(asha, "10:15", "5 days", null)), "WORSE");
        UUID id = ownerJdbc.queryForObject("select id from treatment_checks", UUID.class);

        call(get(DESK), doctorB, null).andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.attention").isEmpty()).andExpect(jsonPath("$.counts.asked").value(0));
        call(post(DESK + "/" + id + "/handled"), doctorB, null).andExpect(status().isNotFound());
        call(get(DESK), null, null).andExpect(status().isUnauthorized());
        assertThat(ownerJdbc.queryForObject("select handled_at is null from treatment_checks", Boolean.class)).isTrue();
        assertThat(ownerJdbc.queryForObject("""
                select count(*) from pg_policies p join pg_class c on c.relname = p.tablename
                where p.tablename = 'treatment_checks' and p.policyname = 'tenant_isolation' and c.relrowsecurity
                """, Integer.class)).isEqualTo(1);
    }
}
