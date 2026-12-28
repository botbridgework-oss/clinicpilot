package com.clinicpilot.signup;

import static com.clinicpilot.support.TestClockConfig.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.clinicpilot.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * A doctor registering a clinic, end to end against the real schema with
 * row-level security on, and what one new clinic can see of another.
 * All people, addresses and numbers are synthetic.
 */
class ClinicSignupIntegrationTest extends IntegrationTestBase {

    private static final String SIGNUP = "/api/v1/public/signup";
    private static final String NEW_PASSWORD = "Synthetic-Owner-Password-1";

    @MockitoBean
    private SignupMailer mailer;

    @BeforeEach
    void openRegistration() {
        ownerJdbc.update("delete from clinic_signups");
        when(mailer.available()).thenReturn(true);
    }

    // -- helpers -------------------------------------------------------------

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private static Map<String, Object> doctor(String email, String phone) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fullName", "Dr. Synthetic Owner");
        body.put("email", email);
        body.put("phone", phone);
        body.put("password", NEW_PASSWORD);
        body.put("confirmPassword", NEW_PASSWORD);
        return body;
    }

    private static Map<String, Object> clinic(String setupToken, String name) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("setupToken", setupToken);
        body.put("name", name);
        body.put("speciality", "Paediatrics");
        body.put("address", "5 Synthetic Road");
        body.put("city", "Nashik");
        body.put("state", "Maharashtra");
        body.put("pincode", "422001");
        body.put("phone", "0000000900");
        body.put("consultationFee", 500);
        body.put("sessions", List.of(
                Map.of("weekday", 1, "startTime", "09:00", "endTime", "13:00", "slotMinutes", 15),
                Map.of("weekday", 1, "startTime", "17:00", "endTime", "20:00", "slotMinutes", 15)));
        return body;
    }

    private String start(String email, String phone) throws Exception {
        return json(send(post(SIGNUP), doctor(email, phone)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("signupId").asText();
    }

    private String emailedCode(String email) {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendCode(eq(email), code.capture());
        return code.getValue();
    }

    private ResultActions verifyCode(String id, String code) throws Exception {
        return send(post(SIGNUP + "/" + id + "/verify"), Map.of("code", code));
    }

    private String verified(String email, String phone) throws Exception {
        String id = start(email, phone);
        return json(verifyCode(id, emailedCode(email.toLowerCase())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("setupToken").asText();
    }

    private JsonNode register(String email, String phone, String name) throws Exception {
        return json(send(post(SIGNUP + "/clinic"), clinic(verified(email, phone), name))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private int count(String sql, Object... args) {
        return ownerJdbc.queryForObject(sql, Integer.class, args);
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    // -- the whole journey ---------------------------------------------------

    @Test
    void aDoctorRegistersAClinicAndIsSignedInAsItsOwner() throws Exception {
        JsonNode session = register("Owner@Example.test", "0000000901", "New Synthetic Clinic");
        String token = session.get("accessToken").asText();
        UUID clinicId = UUID.fromString(session.at("/user/clinicId").asText());

        assertThat(session.at("/user/role").asText()).isEqualTo("DOCTOR");
        assertThat(session.at("/user/owner").asBoolean()).isTrue();
        assertThat(session.at("/user/clinicName").asText()).isEqualTo("New Synthetic Clinic");
        assertThat(clinicId).isNotIn(CLINIC_A, CLINIC_B);

        as(token, get("/api/v1/clinic")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(clinicId.toString()))
                .andExpect(jsonPath("$.phone").value("+910000000900"));
        String doctorId = session.at("/user/id").asText();
        as(token, get("/api/v1/doctors/" + doctorId + "/schedule")).andExpect(jsonPath("$", hasSize(2)));
        // Owner-only and doctor-only features work without any extra role.
        as(token, get("/api/v1/staff")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        as(token, get("/api/v1/medicines")).andExpect(status().isOk());

        Map<String, Object> row = ownerJdbc.queryForMap(
                "select speciality, consultation_fee, email from clinics where id = ?", clinicId);
        assertThat(row.get("speciality")).isEqualTo("Paediatrics");
        assertThat(row.get("consultation_fee").toString()).isEqualTo("500.00");
        assertThat(row.get("email")).isEqualTo("owner@example.test");
        assertThat(count("select count(*) from audit_logs where clinic_id = ? and action = 'CLINIC_REGISTERED'",
                clinicId)).isEqualTo(1);
        // The password is a bcrypt hash on the login, and gone from the signup.
        assertThat(ownerJdbc.queryForObject("select password_hash from users where id = ?::uuid", String.class,
                doctorId)).startsWith("$2");
        assertThat(count("select count(*) from clinic_signups where password_hash is not null")).isZero();

        send(post("/api/v1/auth/login"), Map.of("phone", "0000000901", "password", NEW_PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.clinicId").value(clinicId.toString()));
    }

    @Test
    void nothingExistsUntilTheClinicStepAndABadClinicFormCreatesNothing() throws Exception {
        String setupToken = verified("half@example.test", "0000000902");
        assertThat(count("select count(*) from clinics")).isEqualTo(2);
        send(post("/api/v1/auth/login"), Map.of("phone", "0000000902", "password", NEW_PASSWORD))
                .andExpect(status().isUnauthorized());

        // Overlapping hours are found after the clinic row is written: all of it must roll back.
        Map<String, Object> overlapping = clinic(setupToken, "Overlap Clinic");
        overlapping.put("sessions", List.of(
                Map.of("weekday", 1, "startTime", "09:00", "endTime", "13:00", "slotMinutes", 15),
                Map.of("weekday", 1, "startTime", "12:00", "endTime", "14:00", "slotMinutes", 15)));
        send(post(SIGNUP + "/clinic"), overlapping).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("sessions"));
        assertThat(count("select count(*) from clinics")).isEqualTo(2);
        assertThat(count("select count(*) from users where phone = '+910000000902'")).isZero();

        // The same verified registration can still be finished.
        send(post(SIGNUP + "/clinic"), clinic(setupToken, "Corrected Clinic")).andExpect(status().isCreated());
    }

    // -- validation and duplicates -------------------------------------------

    @Test
    void theDoctorFormIsValidatedOnTheServer() throws Exception {
        Map<String, Object> mismatch = doctor("a@example.test", "0000000903");
        mismatch.put("confirmPassword", "Something-Else-1");
        send(post(SIGNUP), mismatch).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("confirmPassword"));
        send(post(SIGNUP), doctor("not-an-email", "0000000903")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("email"));
        send(post(SIGNUP), doctor("a@example.test", "12345")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("phone"));
        Map<String, Object> weak = doctor("a@example.test", "0000000903");
        weak.put("password", "short");
        send(post(SIGNUP), weak).andExpect(status().isBadRequest());
        verify(mailer, never()).sendCode(any(), any());
    }

    @Test
    void aNumberOrEmailThatAlreadyHasAnAccountIsRefused() throws Exception {
        send(post(SIGNUP), doctor("new@example.test", DOCTOR_A_PHONE)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("phone"));
        register("taken@example.test", "0000000904", "First Clinic");
        send(post(SIGNUP), doctor("TAKEN@example.test", "0000000905")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("email"));
    }

    @Test
    void whenTwoRegistrationsShareANumberOrEmailOnlyTheFirstToFinishWins() throws Exception {
        String first = verified("one@example.test", "0000000906");
        String sameNumber = verified("two@example.test", "0000000906");
        String sameEmail = verified("one@example.test", "0000000907");

        send(post(SIGNUP + "/clinic"), clinic(first, "Winner")).andExpect(status().isCreated());
        for (String late : List.of(sameNumber, sameEmail)) {
            send(post(SIGNUP + "/clinic"), clinic(late, "Too Late")).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ACCOUNT_EXISTS"));
        }
        assertThat(count("select count(*) from clinics where name = 'Too Late'")).isZero();
    }

    @Test
    void pressingCreateSeveralTimesMakesOneClinic() throws Exception {
        String setupToken = verified("double@example.test", "0000000908");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Callable<Integer> attempt = () -> send(post(SIGNUP + "/clinic"), clinic(setupToken, "Once Only"))
                    .andReturn().getResponse().getStatus();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : pool.invokeAll(List.of(attempt, attempt, attempt, attempt))) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("select count(*) from clinics where name = 'Once Only'")).isEqualTo(1);
    }

    // -- the emailed code ----------------------------------------------------

    @Test
    void aCodeStopsWorkingAfterFiveWrongTriesOrWhenItExpires() throws Exception {
        String id = start("guess@example.test", "0000000909");
        String code = emailedCode("guess@example.test");
        for (int i = 0; i < SignupService.MAX_CODE_ATTEMPTS; i++) {
            verifyCode(id, wrong(code)).andExpect(status().isBadRequest());
        }
        verifyCode(id, code).andExpect(status().isBadRequest());

        // Too soon for another code; later it works, and only the newest code does.
        send(post(SIGNUP + "/" + id + "/resend"), Map.of()).andExpect(status().isTooManyRequests());
        ownerJdbc.update("update clinic_signups set last_code_at = now() - interval '2 minutes'");
        send(post(SIGNUP + "/" + id + "/resend"), Map.of()).andExpect(status().isNoContent());
        ownerJdbc.update("update clinic_signups set code_expires_at = now() - interval '1 second'");
        verifyCode(id, emailedCode("guess@example.test")).andExpect(status().isBadRequest());

        ownerJdbc.update("update clinic_signups set last_code_at = now() - interval '2 minutes'");
        send(post(SIGNUP + "/" + id + "/resend"), Map.of()).andExpect(status().isNoContent());
        verifyCode(id, emailedCode("guess@example.test")).andExpect(status().isOk());
    }

    @Test
    void aMadeUpUsedOrExpiredSetupTokenCreatesNothing() throws Exception {
        send(post(SIGNUP + "/clinic"), clinic("made-up", "Nope")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SIGNUP_EXPIRED"));
        String setupToken = verified("late@example.test", "0000000910");
        ownerJdbc.update("update clinic_signups set setup_expires_at = now() - interval '1 second'");
        send(post(SIGNUP + "/clinic"), clinic(setupToken, "Nope")).andExpect(status().isConflict());
        assertThat(count("select count(*) from clinics")).isEqualTo(2);
    }

    @Test
    void spamIsLimited() throws Exception {
        for (int i = 0; i < SignupService.MAX_SIGNUPS_PER_EMAIL_PER_HOUR; i++) {
            start("victim@example.test", "0000000911");
        }
        send(post(SIGNUP), doctor("victim@example.test", "0000000911")).andExpect(status().isTooManyRequests());

        Map<String, Object> bot = doctor("bot@example.test", "0000000912");
        bot.put("leaveBlank", "filled");
        send(post(SIGNUP), bot).andExpect(status().isCreated());
        verify(mailer, never()).sendCode(eq("bot@example.test"), any());

        ownerJdbc.update("update clinic_signups set codes_sent = ?", SignupService.MAX_CODES_PER_HOUR);
        send(post(SIGNUP), doctor("other@example.test", "0000000913")).andExpect(status().isTooManyRequests());
    }

    @Test
    void registrationIsClosedWithoutAnEmailServiceAndSaysSoWhenSendingFails() throws Exception {
        doThrow(new SignupMailer.MailFailedException("refused")).when(mailer).sendCode(any(), any());
        send(post(SIGNUP), doctor("x@example.test", "0000000914")).andExpect(status().isServiceUnavailable());
        when(mailer.available()).thenReturn(false);
        mockMvc.perform(get(SIGNUP)).andExpect(jsonPath("$.open").value(false));
        send(post(SIGNUP), doctor("x@example.test", "0000000914")).andExpect(status().isServiceUnavailable());
    }

    // -- isolation and membership --------------------------------------------

    @Test
    void newClinicsCannotSeeOrChangeEachOther() throws Exception {
        JsonNode one = register("iso1@example.test", "0000000915", "Isolation One");
        JsonNode two = register("iso2@example.test", "0000000916", "Isolation Two");
        String tokenOne = one.get("accessToken").asText();
        String tokenTwo = two.get("accessToken").asText();
        String clinicTwo = two.at("/user/clinicId").asText();
        String doctorTwo = two.at("/user/id").asText();

        String patient = json(as(tokenTwo, post("/api/v1/patients").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("fullName", "Patient Two", "phone", "0000000917",
                        "gender", "FEMALE", "dateOfBirth", "1990-05-17"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String appointment = json(as(tokenTwo, post("/api/v1/appointments").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("patientId", patient, "doctorId", doctorTwo,
                        "type", "WALK_IN", "appointmentDate", TODAY.toString()))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        as(tokenOne, get("/api/v1/patients")).andExpect(jsonPath("$.totalItems").value(0));
        as(tokenOne, get("/api/v1/patients/" + patient)).andExpect(status().isNotFound());
        as(tokenOne, get("/api/v1/appointments/" + appointment + "/prescription")).andExpect(status().isNotFound());
        as(tokenOne, post("/api/v1/appointments/" + appointment + "/start")).andExpect(status().isNotFound());
        as(tokenOne, get("/api/v1/doctors/" + doctorTwo + "/schedule")).andExpect(status().isNotFound());
        as(tokenOne, put("/api/v1/doctors/" + doctorTwo + "/schedule").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sessions\":[]}")).andExpect(status().isNotFound());
        as(tokenOne, get("/api/v1/staff")).andExpect(jsonPath("$", hasSize(1)));

        // A clinic id sent by the browser, however it is sent, changes nothing.
        as(tokenOne, get("/api/v1/clinic").param("clinicId", clinicTwo).header("X-Clinic-Id", clinicTwo))
                .andExpect(jsonPath("$.name").value("Isolation One"));
        Map<String, Object> smuggled = clinic(verified("iso3@example.test", "0000000918"), "Isolation Three");
        smuggled.put("clinicId", clinicTwo);
        send(post(SIGNUP + "/clinic"), smuggled).andExpect(status().isCreated());
        assertThat(count("select count(*) from users where clinic_id = ?::uuid", clinicTwo)).isEqualTo(1);
    }

    @Test
    void aTokenStopsWorkingOnceItsUserOrClinicIsSwitchedOff() throws Exception {
        String receptionist = tokenFor(RECEPTIONIST_A_PHONE);
        ownerJdbc.update("update users set active = false where id = ?", RECEPTIONIST_A);
        as(receptionist, get("/api/v1/patients")).andExpect(status().isUnauthorized());

        String owner = register("off@example.test", "0000000919", "Switched Off").get("accessToken").asText();
        ownerJdbc.update("update clinics set status = 'SUSPENDED' where name = 'Switched Off'");
        as(owner, get("/api/v1/patients")).andExpect(status().isUnauthorized());
    }

    @Test
    void everyClinicTableRequiresAClinicIdAndHasRowLevelSecurity() {
        List<String> unprotected = ownerJdbc.queryForList("""
                select c.relname from pg_class c
                where c.relnamespace = 'public'::regnamespace and c.relkind = 'r'
                  and c.relname not in ('flyway_schema_history', 'clinics')
                  and not (c.relrowsecurity and exists (
                      select 1 from pg_attribute a
                      where a.attrelid = c.oid and a.attname = 'clinic_id' and a.attnotnull))
                """, String.class);
        assertThat(unprotected).isEmpty();
    }
}
