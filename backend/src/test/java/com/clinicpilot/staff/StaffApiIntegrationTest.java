package com.clinicpilot.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.clinicpilot.support.IntegrationTestBase;

/** The staff API end to end. All people and numbers are synthetic. */
class StaffApiIntegrationTest extends IntegrationTestBase {

    private static final String STAFF = "/api/v1/staff";
    private static final String NEW_PHONE = "+910000000150";
    private static final String NEW_PASSWORD = "Synthetic-New-Password-2";

    private String ownerA;

    @BeforeEach
    void signIn() throws Exception {
        ownerA = tokenFor(DOCTOR_A_PHONE);
    }

    private static Map<String, Object> newStaff(String role) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fullName", "Reception  Beta");
        body.put("phone", "00000 00150");
        body.put("role", role);
        body.put("password", NEW_PASSWORD);
        return body;
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               String token, Object body) throws Exception {
        return mockMvc.perform(request
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions login(String phone, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("phone", phone, "password", password))));
    }

    @Test
    void ownerListsOnlyTheirOwnClinicsStaffWithoutCredentials() throws Exception {
        mockMvc.perform(get(STAFF).header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].owner").value(true))
                .andExpect(jsonPath("$[*].phone", not(hasItem(DOCTOR_B_PHONE))))
                .andExpect(jsonPath("$[0].passwordHash").doesNotExist());
    }

    @Test
    void ownerAddsAReceptionistWhoCanThenSignIn() throws Exception {
        send(post(STAFF), ownerA, newStaff("RECEPTIONIST"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fullName").value("Reception Beta"))
                .andExpect(jsonPath("$.phone").value(NEW_PHONE))
                .andExpect(jsonPath("$.role").value("RECEPTIONIST"))
                .andExpect(jsonPath("$.owner").value(false))
                .andExpect(jsonPath("$.active").value(true));

        login(NEW_PHONE, NEW_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.clinicId").value(CLINIC_A.toString()));

        assertThat(ownerJdbc.queryForObject(
                "select count(*) from audit_logs where action = 'STAFF_CREATED' and new_value::text like '%assword%'",
                Integer.class)).isZero();
        assertThat(ownerJdbc.queryForObject(
                "select count(*) from audit_logs where action = 'STAFF_CREATED'", Integer.class)).isEqualTo(1);
    }

    @Test
    void aNewDoctorAppearsInTheDoctorList() throws Exception {
        Map<String, Object> body = newStaff("DOCTOR");
        body.put("registrationNo", "SYN-0150");
        send(post(STAFF), ownerA, body).andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/doctors").header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(jsonPath("$[*].registrationNo", hasItem("SYN-0150")));
    }

    @Test
    void refusesAMobileNumberThatAlreadyHasALoginEvenInAnotherClinic() throws Exception {
        Map<String, Object> body = newStaff("RECEPTIONIST");
        body.put("phone", DOCTOR_B_PHONE);
        send(post(STAFF), ownerA, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("phone"));
    }

    @Test
    void rejectsAShortPasswordAndAnUnknownRole() throws Exception {
        Map<String, Object> body = newStaff("ADMIN");
        body.put("password", "short");
        send(post(STAFF), ownerA, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("password")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("role")));
    }

    @Test
    void onlyTheOwnerManagesStaff() throws Exception {
        String otherDoctor = tokenFor(DOCTOR_A2_PHONE);
        String receptionist = tokenFor(RECEPTIONIST_A_PHONE);

        mockMvc.perform(get(STAFF).header(HttpHeaders.AUTHORIZATION, bearer(otherDoctor)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(STAFF).header(HttpHeaders.AUTHORIZATION, bearer(receptionist)))
                .andExpect(status().isForbidden());
        send(post(STAFF), otherDoctor, newStaff("RECEPTIONIST")).andExpect(status().isForbidden());
        mockMvc.perform(get(STAFF)).andExpect(status().isUnauthorized());
    }

    @Test
    void deactivatingStopsSignInAndReactivatingRestoresIt() throws Exception {
        send(put(STAFF + "/" + RECEPTIONIST_A + "/active"), ownerA, Map.of("active", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        login(RECEPTIONIST_A_PHONE, PASSWORD).andExpect(status().isUnauthorized());

        send(put(STAFF + "/" + RECEPTIONIST_A + "/active"), ownerA, Map.of("active", true))
                .andExpect(status().isOk());
        login(RECEPTIONIST_A_PHONE, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void theOwnersLoginCannotBeDeactivated() throws Exception {
        send(put(STAFF + "/" + DOCTOR_A + "/active"), ownerA, Map.of("active", false))
                .andExpect(status().isConflict());
    }

    @Test
    void resettingAPasswordReplacesTheOldOneAndClearsALock() throws Exception {
        ownerJdbc.update("update users set failed_login_attempts = 5, locked_until = now() + interval '1 hour' "
                + "where id = ?", RECEPTIONIST_A);

        send(put(STAFF + "/" + RECEPTIONIST_A + "/password"), ownerA, Map.of("password", NEW_PASSWORD))
                .andExpect(status().isOk());

        login(RECEPTIONIST_A_PHONE, PASSWORD).andExpect(status().isUnauthorized());
        login(RECEPTIONIST_A_PHONE, NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void staffOfAnotherClinicCannotBeTouched() throws Exception {
        send(put(STAFF + "/" + DOCTOR_B + "/password"), ownerA, Map.of("password", NEW_PASSWORD))
                .andExpect(status().isNotFound());
        send(put(STAFF + "/" + DOCTOR_B + "/active"), ownerA, Map.of("active", false))
                .andExpect(status().isNotFound());
        login(DOCTOR_B_PHONE, PASSWORD).andExpect(status().isOk());
    }
}
