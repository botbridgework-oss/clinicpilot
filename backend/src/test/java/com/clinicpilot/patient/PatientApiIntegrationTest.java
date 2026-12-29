package com.clinicpilot.patient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.clinicpilot.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * End-to-end tests of the patient API: HTTP, security, service, Hibernate and
 * the real PostgreSQL schema. All patient data is synthetic.
 */
class PatientApiIntegrationTest extends IntegrationTestBase {

    private static final String PATIENTS = "/api/v1/patients";

    private String doctorA;
    private String receptionistA;
    private String doctorB;

    @BeforeEach
    void signIn() throws Exception {
        doctorA = tokenFor(DOCTOR_A_PHONE);
        receptionistA = tokenFor(RECEPTIONIST_A_PHONE);
        doctorB = tokenFor(DOCTOR_B_PHONE);
    }

    // -- helpers -------------------------------------------------------------

    private static Map<String, Object> patient(String fullName, String phone) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fullName", fullName);
        body.put("phone", phone);
        body.put("gender", "FEMALE");
        return body;
    }

    private ResultActions register(String token, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post(PATIENTS)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private JsonNode registered(String token, Map<String, Object> body) throws Exception {
        return json(register(token, body)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private ResultActions search(String token, String query) throws Exception {
        return mockMvc.perform(get(PATIENTS)
                .param("q", query)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private void setDuplicatePolicy(java.util.UUID clinicId, String policy) {
        ownerJdbc.update("update clinics set patient_duplicate_policy = ? where id = ?", policy, clinicId);
    }

    // -- registration --------------------------------------------------------

    @Nested
    class Registration {

        @Test
        void registersPatientWithAllFields() throws Exception {
            Map<String, Object> body = patient("  Asha   Synthetic ", "00000 00111");
            body.put("dateOfBirth", "1990-05-17");
            body.put("address", "4 Placeholder Road");
            body.put("city", "Pune");
            body.put("pincode", "411002");
            body.put("bloodGroup", "AB+");
            body.put("allergies", "Penicillin");
            body.put("medicalNotes", "Synthetic note");
            body.put("whatsappOptIn", true);

            String location = register(receptionistA, body)
                    .andExpect(status().isCreated())
                    .andExpect(header().exists(HttpHeaders.LOCATION))
                    .andExpect(jsonPath("$.patientCode").value("P-000001"))
                    .andExpect(jsonPath("$.fullName").value("Asha Synthetic"))
                    .andExpect(jsonPath("$.phone").value("+910000000111"))
                    .andExpect(jsonPath("$.dateOfBirth").value("1990-05-17"))
                    .andExpect(jsonPath("$.dobEstimated").value(false))
                    .andExpect(jsonPath("$.gender").value("FEMALE"))
                    .andExpect(jsonPath("$.bloodGroup").value("AB+"))
                    .andExpect(jsonPath("$.whatsappOptIn").value(true))
                    .andExpect(jsonPath("$.version").value(0))
                    .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);

            mockMvc.perform(get(location).header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.fullName").value("Asha Synthetic"))
                    .andExpect(jsonPath("$.allergies").value("Penicillin"));

            // The row belongs to the caller's clinic and records who created it.
            Map<String, Object> row = ownerJdbc.queryForMap(
                    "select clinic_id, created_by, whatsapp_opt_in_at from patients where patient_code = 'P-000001'");
            assertThat(row.get("clinic_id")).isEqualTo(CLINIC_A);
            assertThat(row.get("created_by")).isEqualTo(RECEPTIONIST_A);
            assertThat(row.get("whatsapp_opt_in_at")).isNotNull();
        }

        @Test
        void patientNumbersAreSequentialWithinAClinicAndIndependentAcrossClinics() throws Exception {
            assertThat(registered(doctorA, patient("First Alpha", "0000000111")).get("patientCode").asText())
                    .isEqualTo("P-000001");
            assertThat(registered(receptionistA, patient("Second Alpha", "0000000112")).get("patientCode").asText())
                    .isEqualTo("P-000002");
            assertThat(registered(doctorB, patient("First Beta", "0000000211")).get("patientCode").asText())
                    .isEqualTo("P-000001");
            assertThat(registered(doctorA, patient("Third Alpha", "0000000113")).get("patientCode").asText())
                    .isEqualTo("P-000003");
        }

        @Test
        void ageIsStoredAsAnEstimatedDateOfBirth() throws Exception {
            Map<String, Object> body = patient("Aged Synthetic", "0000000114");
            body.put("ageYears", 40);

            JsonNode created = registered(doctorA, body);

            assertThat(created.get("dobEstimated").asBoolean()).isTrue();
            assertThat(created.get("ageYears").asInt()).isEqualTo(40);
            assertThat(LocalDate.parse(created.get("dateOfBirth").asText()).getYear())
                    .isBetween(LocalDate.now().getYear() - 41, LocalDate.now().getYear() - 39);
        }

        @Test
        void aClinicIdInTheRequestBodyIsIgnored() throws Exception {
            Map<String, Object> body = patient("Smuggled Synthetic", "0000000115");
            body.put("clinicId", CLINIC_B.toString());

            registered(doctorA, body);

            assertThat(ownerJdbc.queryForObject(
                    "select clinic_id from patients where full_name = 'Smuggled Synthetic'", java.util.UUID.class))
                    .isEqualTo(CLINIC_A);
        }

        @Test
        void registrationIsWrittenToTheAuditLog() throws Exception {
            JsonNode created = registered(doctorA, patient("Audited Synthetic", "0000000116"));

            Map<String, Object> audit = ownerJdbc.queryForMap(
                    "select clinic_id, user_id, action, entity_type from audit_logs where entity_id = ?::uuid",
                    created.get("id").asText());
            assertThat(audit.get("clinic_id")).isEqualTo(CLINIC_A);
            assertThat(audit.get("user_id")).isEqualTo(DOCTOR_A);
            assertThat(audit.get("action")).isEqualTo("PATIENT_CREATED");
            assertThat(audit.get("entity_type")).isEqualTo("PATIENT");
        }
    }

    // -- validation ----------------------------------------------------------

    @Nested
    class Validation {

        @Test
        void requiredFieldsAreReported() throws Exception {
            register(doctorA, new LinkedHashMap<>())
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.title").value("Validation failed"))
                    .andExpect(jsonPath("$.errors[*].field",
                            containsInAnyOrder("fullName", "phone", "gender")));
        }

        @Test
        void blankNameIsRejected() throws Exception {
            register(doctorA, patient("   ", "0000000111"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[*].field", hasItem("fullName")));
        }

        @Test
        void invalidMobileNumbersAreRejected() throws Exception {
            for (String phone : new String[] {"12345", "5812345678", "98123abc78", "+19812345678", "98123456789"}) {
                register(doctorA, patient("Phone Synthetic", phone))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.errors[0].field").value("phone"));
            }
        }

        @Test
        void futureDateOfBirthIsRejected() throws Exception {
            Map<String, Object> body = patient("Future Synthetic", "0000000111");
            body.put("dateOfBirth", LocalDate.now().plusDays(2).toString());

            register(doctorA, body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[*].field", hasItem("dateOfBirth")));
        }

        @Test
        void implausibleAgeAndBadPincodeAreRejected() throws Exception {
            Map<String, Object> body = patient("Range Synthetic", "0000000111");
            body.put("ageYears", 150);
            body.put("pincode", "0411");

            register(doctorA, body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("ageYears", "pincode")));
        }

        @Test
        void unknownGenderOrBloodGroupIsRejected() throws Exception {
            Map<String, Object> badGender = patient("Enum Synthetic", "0000000111");
            badGender.put("gender", "UNKNOWN");
            register(doctorA, badGender).andExpect(status().isBadRequest());

            Map<String, Object> badBloodGroup = patient("Enum Synthetic", "0000000111");
            badBloodGroup.put("bloodGroup", "Z+");
            register(doctorA, badBloodGroup).andExpect(status().isBadRequest());
        }

        @Test
        void nothingIsSavedWhenValidationFails() throws Exception {
            register(doctorA, patient("Phone Synthetic", "12345")).andExpect(status().isBadRequest());

            assertThat(ownerJdbc.queryForObject("select count(*) from patients", Long.class)).isZero();
            assertThat(ownerJdbc.queryForObject(
                    "select next_patient_no from clinics where id = ?", Integer.class, CLINIC_A)).isEqualTo(1);
        }
    }

    // -- duplicate policy ----------------------------------------------------

    @Nested
    class DuplicatePolicies {

        @Test
        void defaultPolicyRejectsSameNameAndPhoneButAllowsFamilyMembers() throws Exception {
            JsonNode first = registered(doctorA, patient("Ravi Synthetic", "0000000111"));

            register(receptionistA, patient("ravi  SYNTHETIC", "+91 00000 00111"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DUPLICATE_PATIENT"))
                    .andExpect(jsonPath("$.existingPatient.id").value(first.get("id").asText()))
                    .andExpect(jsonPath("$.existingPatient.patientCode").value("P-000001"));

            // Same phone, different person: allowed under NAME_AND_PHONE.
            register(receptionistA, patient("Sita Synthetic", "0000000111")).andExpect(status().isCreated());

            // The rejected attempt did not use up a patient number.
            assertThat(ownerJdbc.queryForObject("select count(*) from patients", Long.class)).isEqualTo(2);
            assertThat(ownerJdbc.queryForObject(
                    "select max(patient_code) from patients", String.class)).isEqualTo("P-000002");
        }

        @Test
        void phonePolicyRejectsAnySecondPatientOnTheSameNumber() throws Exception {
            setDuplicatePolicy(CLINIC_A, "PHONE");
            registered(doctorA, patient("Ravi Synthetic", "0000000111"));

            register(doctorA, patient("Sita Synthetic", "0000000111"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DUPLICATE_PATIENT"));
        }

        @Test
        void nonePolicyAllowsIdenticalRegistrations() throws Exception {
            setDuplicatePolicy(CLINIC_A, "NONE");
            registered(doctorA, patient("Ravi Synthetic", "0000000111"));

            register(doctorA, patient("Ravi Synthetic", "0000000111")).andExpect(status().isCreated());
        }

        @Test
        void policyIsPerClinic() throws Exception {
            setDuplicatePolicy(CLINIC_A, "PHONE");
            registered(doctorB, patient("Ravi Synthetic", "0000000211"));

            // Clinic B still uses the default, so a family member is fine there.
            register(doctorB, patient("Sita Synthetic", "0000000211")).andExpect(status().isCreated());
        }

        @Test
        void theSamePersonCanBeRegisteredAtTwoClinics() throws Exception {
            registered(doctorA, patient("Ravi Synthetic", "0000000111"));

            register(doctorB, patient("Ravi Synthetic", "0000000111")).andExpect(status().isCreated());
        }

        @Test
        void updateCannotTurnAPatientIntoADuplicate() throws Exception {
            registered(doctorA, patient("Ravi Synthetic", "0000000111"));
            JsonNode second = registered(doctorA, patient("Ravi Synthetic", "0000000112"));

            Map<String, Object> body = patient("Ravi Synthetic", "0000000111");
            body.put("version", second.get("version").asLong());

            mockMvc.perform(put(PATIENTS + "/" + second.get("id").asText())
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(body)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DUPLICATE_PATIENT"));
        }
    }

    // -- update --------------------------------------------------------------

    @Nested
    class Update {

        @Test
        void updatesPatientAndKeepsThePatientNumber() throws Exception {
            JsonNode created = registered(doctorA, patient("Before Synthetic", "0000000111"));

            Map<String, Object> body = patient("After Synthetic", "0000000119");
            body.put("gender", "OTHER");
            body.put("city", "Nashik");
            body.put("version", created.get("version").asLong());

            mockMvc.perform(put(PATIENTS + "/" + created.get("id").asText())
                            .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(body)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.patientCode").value("P-000001"))
                    .andExpect(jsonPath("$.fullName").value("After Synthetic"))
                    .andExpect(jsonPath("$.phone").value("+910000000119"))
                    .andExpect(jsonPath("$.gender").value("OTHER"))
                    .andExpect(jsonPath("$.city").value("Nashik"))
                    .andExpect(jsonPath("$.version").value(1));

            assertThat(ownerJdbc.queryForObject(
                    "select count(*) from audit_logs where action = 'PATIENT_UPDATED' and entity_id = ?::uuid",
                    Long.class, created.get("id").asText())).isEqualTo(1);
        }

        @Test
        void staleVersionIsRejected() throws Exception {
            JsonNode created = registered(doctorA, patient("Stale Synthetic", "0000000111"));
            String url = PATIENTS + "/" + created.get("id").asText();

            Map<String, Object> first = patient("Stale Synthetic One", "0000000111");
            first.put("version", 0);
            mockMvc.perform(put(url).header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(first)))
                    .andExpect(status().isOk());

            Map<String, Object> second = patient("Stale Synthetic Two", "0000000111");
            second.put("version", 0);
            mockMvc.perform(put(url).header(HttpHeaders.AUTHORIZATION, bearer(receptionistA))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(second)))
                    .andExpect(status().isConflict());
        }

        @Test
        void versionIsRequired() throws Exception {
            JsonNode created = registered(doctorA, patient("Versionless Synthetic", "0000000111"));

            mockMvc.perform(put(PATIENTS + "/" + created.get("id").asText())
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(patient("Versionless Synthetic", "0000000111"))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("version"));
        }

        @Test
        void unknownPatientIsNotFound() throws Exception {
            Map<String, Object> body = patient("Ghost Synthetic", "0000000111");
            body.put("version", 0);

            mockMvc.perform(put(PATIENTS + "/" + java.util.UUID.randomUUID())
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorA))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(body)))
                    .andExpect(status().isNotFound());
        }
    }

    // -- search and list -----------------------------------------------------

    @Nested
    class SearchAndList {

        @BeforeEach
        void registerPatients() throws Exception {
            registered(doctorA, patient("Asha Kulkarni", "0000000111"));   // P-000001
            registered(doctorA, patient("Ashok Patil", "0000000112"));     // P-000002
            registered(doctorA, patient("Meena Patil", "0000000113"));     // P-000003
            registered(doctorA, patient("Zubin 100% Irani", "0000022222")); // P-000004
        }

        @Test
        void searchesByPartOfTheNameIgnoringCase() throws Exception {
            search(doctorA, "ASH")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalItems").value(2))
                    .andExpect(jsonPath("$.items[*].fullName",
                            containsInAnyOrder("Asha Kulkarni", "Ashok Patil")));

            search(doctorA, "patil")
                    .andExpect(jsonPath("$.items[*].fullName",
                            containsInAnyOrder("Ashok Patil", "Meena Patil")));
        }

        @Test
        void searchesByPhoneDigits() throws Exception {
            search(doctorA, "22222")
                    .andExpect(jsonPath("$.items[*].fullName", contains("Zubin 100% Irani")));

            search(doctorA, "00000 00113")
                    .andExpect(jsonPath("$.items[*].fullName", contains("Meena Patil")));
        }

        @Test
        void searchesByPatientNumber() throws Exception {
            search(doctorA, "p-000002")
                    .andExpect(jsonPath("$.items[*].fullName", contains("Ashok Patil")));
        }

        @Test
        void wildcardCharactersAreMatchedLiterally() throws Exception {
            search(doctorA, "%").andExpect(jsonPath("$.items[*].fullName", contains("Zubin 100% Irani")));
            search(doctorA, "_").andExpect(jsonPath("$.totalItems").value(0));
        }

        @Test
        void noMatchReturnsAnEmptyPage() throws Exception {
            search(doctorA, "nobody")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(0)))
                    .andExpect(jsonPath("$.totalItems").value(0))
                    .andExpect(jsonPath("$.totalPages").value(0));
        }

        @Test
        void listIsPaginatedAndSortable() throws Exception {
            mockMvc.perform(get(PATIENTS)
                            .param("size", "3").param("page", "0").param("sort", "patientCode,asc")
                            .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].patientCode", contains("P-000001", "P-000002", "P-000003")))
                    .andExpect(jsonPath("$.page").value(0))
                    .andExpect(jsonPath("$.size").value(3))
                    .andExpect(jsonPath("$.totalItems").value(4))
                    .andExpect(jsonPath("$.totalPages").value(2));

            mockMvc.perform(get(PATIENTS)
                            .param("size", "3").param("page", "1").param("sort", "patientCode,asc")
                            .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(jsonPath("$.items[*].patientCode", contains("P-000004")));
        }

        @Test
        void pageSizeIsCapped() throws Exception {
            mockMvc.perform(get(PATIENTS).param("size", "100000")
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.size").value(100));
        }

        @Test
        void softDeletedPatientsAreHidden() throws Exception {
            ownerJdbc.update("update patients set deleted_at = now() where patient_code = 'P-000003'");

            search(doctorA, "patil").andExpect(jsonPath("$.items[*].fullName", contains("Ashok Patil")));
        }
    }

    // -- unauthorised access -------------------------------------------------

    @Nested
    class UnauthorisedAccess {

        @Test
        void everyEndpointRequiresAToken() throws Exception {
            String anyId = java.util.UUID.randomUUID().toString();
            String body = objectMapper.writeValueAsString(patient("Anonymous Synthetic", "0000000111"));

            mockMvc.perform(get(PATIENTS)).andExpect(status().isUnauthorized());
            mockMvc.perform(get(PATIENTS + "/" + anyId)).andExpect(status().isUnauthorized());
            mockMvc.perform(post(PATIENTS).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnauthorized());
            mockMvc.perform(put(PATIENTS + "/" + anyId).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnauthorized());

            assertThat(ownerJdbc.queryForObject("select count(*) from patients", Long.class)).isZero();
        }

        @Test
        void malformedOrTamperedTokensAreRejected() throws Exception {
            mockMvc.perform(get(PATIENTS).header(HttpHeaders.AUTHORIZATION, "Bearer not-a-token"))
                    .andExpect(status().isUnauthorized());

            // Change the first character of the signature. (The last one holds
            // two unused bits, so changing it can leave the signature the same.)
            int first = doctorA.lastIndexOf('.') + 1;
            String tampered = doctorA.substring(0, first) + (doctorA.charAt(first) == 'A' ? 'B' : 'A')
                    + doctorA.substring(first + 1);
            mockMvc.perform(get(PATIENTS).header(HttpHeaders.AUTHORIZATION, bearer(tampered)))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void loginFailsWithWrongPasswordOrUnknownNumber() throws Exception {
            mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    Map.of("phone", DOCTOR_A_PHONE, "password", "wrong-password"))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.accessToken").doesNotExist());

            mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    Map.of("phone", "+910000000999", "password", PASSWORD))))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void deactivatedUserCannotSignIn() throws Exception {
            ownerJdbc.update("update users set active = false where id = ?", RECEPTIONIST_A);

            mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    Map.of("phone", RECEPTIONIST_A_PHONE, "password", PASSWORD))))
                    .andExpect(status().isUnauthorized());
        }
    }

    // -- clinic isolation ----------------------------------------------------

    @Nested
    class ClinicIsolation {

        private String patientOfA;

        @BeforeEach
        void registerOnePatientPerClinic() throws Exception {
            patientOfA = registered(doctorA, patient("Alpha Only Synthetic", "0000000111")).get("id").asText();
            registered(doctorB, patient("Beta Only Synthetic", "0000000211"));
        }

        @Test
        void clinicBCannotRetrieveClinicAPatientById() throws Exception {
            mockMvc.perform(get(PATIENTS + "/" + patientOfA).header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                    .andExpect(status().isNotFound());

            // The same request from clinic A succeeds, so the 404 is isolation.
            mockMvc.perform(get(PATIENTS + "/" + patientOfA).header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                    .andExpect(status().isOk());
        }

        @Test
        void eachClinicListsOnlyItsOwnPatients() throws Exception {
            mockMvc.perform(get(PATIENTS).header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                    .andExpect(jsonPath("$.items[*].fullName", contains("Alpha Only Synthetic")))
                    .andExpect(jsonPath("$.totalItems").value(1));

            mockMvc.perform(get(PATIENTS).header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                    .andExpect(jsonPath("$.items[*].fullName", contains("Beta Only Synthetic")))
                    .andExpect(jsonPath("$.totalItems").value(1));
        }

        @Test
        void searchDoesNotCrossClinics() throws Exception {
            search(doctorB, "Alpha").andExpect(jsonPath("$.totalItems").value(0));
            search(doctorB, "0000000111").andExpect(jsonPath("$.totalItems").value(0));
            search(doctorB, "Synthetic").andExpect(jsonPath("$.totalItems").value(1));
        }

        @Test
        void clinicBCannotUpdateClinicAPatient() throws Exception {
            Map<String, Object> body = patient("Hijacked Synthetic", "0000000111");
            body.put("version", 0);

            mockMvc.perform(put(PATIENTS + "/" + patientOfA)
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorB))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(body)))
                    .andExpect(status().isNotFound());

            assertThat(ownerJdbc.queryForObject(
                    "select full_name from patients where id = ?::uuid", String.class, patientOfA))
                    .isEqualTo("Alpha Only Synthetic");
        }

        @Test
        void duplicateErrorNeverRevealsAnotherClinicsPatient() throws Exception {
            // Clinic B registers the very person clinic A already has: no
            // conflict, and no hint that clinic A knows them.
            register(doctorB, patient("Alpha Only Synthetic", "0000000111"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.existingPatient").doesNotExist());
        }
    }
}
