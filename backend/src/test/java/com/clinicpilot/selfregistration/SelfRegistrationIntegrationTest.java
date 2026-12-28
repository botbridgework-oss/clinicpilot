package com.clinicpilot.selfregistration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.clinicpilot.support.IntegrationTestBase;

/** QR self-registration end to end: the link, the public form and the front desk. All data is synthetic. */
class SelfRegistrationIntegrationTest extends IntegrationTestBase {

    private static final String API = "/api/v1/self-registration";
    private static final String PUBLIC = "/api/v1/public/registration/";

    private String ownerA;
    private String receptionistA;
    private String ownerB;
    private String token;

    @BeforeEach
    void arrange() throws Exception {
        ownerA = tokenFor(DOCTOR_A_PHONE);
        receptionistA = tokenFor(RECEPTIONIST_A_PHONE);
        ownerB = tokenFor(DOCTOR_B_PHONE);
        token = json(as(ownerA, post(API + "/link")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("token").asText();
    }

    private ResultActions as(String bearerToken, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(bearerToken)));
    }

    private static Map<String, Object> form(String name, String phone) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fullName", name);
        body.put("phone", phone);
        body.put("gender", "FEMALE");
        body.put("ageYears", 34);
        body.put("city", "Pune");
        body.put("allergies", "Synthetic allergy");
        body.put("whatsappOptIn", true);
        return body;
    }

    private ResultActions submit(String linkToken, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post(PUBLIC + linkToken).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private String onlyPendingId() throws Exception {
        return json(as(receptionistA, get(API + "/requests")).andExpect(jsonPath("$", hasSize(1)))
                .andReturn().getResponse().getContentAsString()).get(0).get("id").asText();
    }

    @Test
    void thePublicFormShowsOnlyTheClinicsName() throws Exception {
        mockMvc.perform(get(PUBLIC + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clinicName").value("Synthetic Clinic A"))
                .andExpect(jsonPath("$.*", hasSize(2)))
                .andExpect(jsonPath("$.bookingEnabled").value(false));
    }

    @Test
    void anUnknownOrSwitchedOffLinkIsRefused() throws Exception {
        mockMvc.perform(get(PUBLIC + "x".repeat(32))).andExpect(status().isNotFound());
        mockMvc.perform(get(PUBLIC + "short")).andExpect(status().isNotFound());

        as(ownerA, delete(API + "/link")).andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(get(PUBLIC + token)).andExpect(status().isNotFound());
        submit(token, form("Asha Synthetic", "0000000111")).andExpect(status().isNotFound());
    }

    @Test
    void replacingTheLinkStopsTheOldOne() throws Exception {
        String replaced = json(as(ownerA, post(API + "/link")).andReturn().getResponse().getContentAsString())
                .get("token").asText();

        assertThat(replaced).isNotEqualTo(token).hasSizeGreaterThanOrEqualTo(32);
        mockMvc.perform(get(PUBLIC + token)).andExpect(status().isNotFound());
        mockMvc.perform(get(PUBLIC + replaced)).andExpect(status().isOk());
    }

    @Test
    void aSubmissionWaitsForTheDeskAndCreatesNoPatientByItself() throws Exception {
        submit(token, form("Asha  Synthetic", "00000 00111"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        assertThat(ownerJdbc.queryForObject("select count(*) from patients", Integer.class)).isZero();
        as(receptionistA, get(API + "/requests"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].fullName").value("Asha Synthetic"))
                .andExpect(jsonPath("$[0].phone").value("+910000000111"))
                .andExpect(jsonPath("$[0].ageYears").value(34));
        // Another clinic sees nothing of it.
        as(ownerB, get(API + "/requests")).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void confirmingRegistersThePatientLikeTheFrontDeskWould() throws Exception {
        submit(token, form("Asha Synthetic", "0000000111")).andExpect(status().isNoContent());
        String request = onlyPendingId();

        as(receptionistA, post(API + "/requests/" + request + "/confirm"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.patientCode").value("P-000001"))
                .andExpect(jsonPath("$.fullName").value("Asha Synthetic"))
                .andExpect(jsonPath("$.dobEstimated").value(true))
                .andExpect(jsonPath("$.allergies").value("Synthetic allergy"));

        as(receptionistA, get(API + "/requests")).andExpect(jsonPath("$", hasSize(0)));
        as(receptionistA, get("/api/v1/patients")).andExpect(jsonPath("$.totalItems").value(1));
        assertThat(ownerJdbc.queryForList("select action from audit_logs where clinic_id = ?", String.class, CLINIC_A))
                .contains("PATIENT_CREATED", "SELF_REGISTRATION_CONFIRMED");
        // Already decided: it cannot be confirmed twice.
        as(receptionistA, post(API + "/requests/" + request + "/confirm")).andExpect(status().isNotFound());
    }

    @Test
    void aReturningPatientIsMatchedInsteadOfAddedTwice() throws Exception {
        submit(token, form("Asha Synthetic", "0000000111")).andExpect(status().isNoContent());
        as(receptionistA, post(API + "/requests/" + onlyPendingId() + "/confirm")).andExpect(status().isCreated());

        submit(token, form("Asha Synthetic", "0000000111")).andExpect(status().isNoContent());
        String again = onlyPendingId();
        as(receptionistA, post(API + "/requests/" + again + "/confirm"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_PATIENT"))
                .andExpect(jsonPath("$.existingPatient.patientCode").value("P-000001"));

        // Still waiting, until the desk sets it aside.
        as(receptionistA, post(API + "/requests/" + again + "/reject")).andExpect(status().isNoContent());
        as(receptionistA, get(API + "/requests")).andExpect(jsonPath("$", hasSize(0)));
        assertThat(ownerJdbc.queryForObject("select count(*) from patients", Integer.class)).isEqualTo(1);
    }

    @Test
    void theFormIsValidated() throws Exception {
        Map<String, Object> bad = form("", "12345");
        bad.put("gender", null);
        bad.put("pincode", "12");
        submit(token, bad)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field",
                        org.hamcrest.Matchers.hasItems("fullName", "gender", "pincode")));

        submit(token, form("Asha Synthetic", "12345"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("phone"));
        as(receptionistA, get(API + "/requests")).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void oneMobileNumberCannotFloodTheDesk() throws Exception {
        for (int i = 1; i <= SelfRegistrationService.MAX_PENDING_PER_PHONE; i++) {
            submit(token, form("Family Member " + i, "0000000111")).andExpect(status().isNoContent());
        }
        submit(token, form("One Too Many", "0000000111")).andExpect(status().isTooManyRequests());
        submit(token, form("Someone Else", "0000000112")).andExpect(status().isNoContent());
    }

    @Test
    void onlyTheOwnerChangesTheLinkAndOnlyStaffSeeRequests() throws Exception {
        as(receptionistA, get(API + "/link")).andExpect(jsonPath("$.token").value(token));
        as(receptionistA, post(API + "/link")).andExpect(status().isForbidden());
        as(tokenFor(DOCTOR_A2_PHONE), post(API + "/link")).andExpect(status().isForbidden());
        as(receptionistA, delete(API + "/link")).andExpect(status().isForbidden());
        mockMvc.perform(get(API + "/requests")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(API + "/link")).andExpect(status().isUnauthorized());

        // Another clinic cannot decide this clinic's requests.
        submit(token, form("Asha Synthetic", "0000000111")).andExpect(status().isNoContent());
        String request = onlyPendingId();
        as(ownerB, post(API + "/requests/" + request + "/confirm")).andExpect(status().isNotFound());
        as(ownerB, post(API + "/requests/" + request + "/reject")).andExpect(status().isNotFound());
    }
}
