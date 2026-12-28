package com.clinicpilot.prescription;

import static com.clinicpilot.support.TestClockConfig.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.clinicpilot.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Prescriptions end to end against the real PostgreSQL schema: who may write
 * and sign, what signing needs, immutability, the audit trail, the PDF and
 * clinic isolation. The clock is frozen at 10:00 on {@code TODAY}.
 * Every medicine line is synthetic test data, not clinical guidance.
 */
class PrescriptionApiIntegrationTest extends IntegrationTestBase {

    private static final String PRESCRIPTIONS = "/api/v1/prescriptions";

    private String doctorA;        // the doctor of the visit: registration SYN-MH-0001
    private String doctorA2;       // another doctor of the same clinic
    private String receptionistA;
    private String doctorB;        // another clinic

    private String asha;
    private String visit;          // Asha with doctor A today, checked in

    @BeforeEach
    void arrange() throws Exception {
        for (int weekday = 1; weekday <= 7; weekday++) {
            insertSession(CLINIC_A, DOCTOR_A, weekday);
            insertSession(CLINIC_A, DOCTOR_A2, weekday);
            insertSession(CLINIC_B, DOCTOR_B, weekday);
        }
        ownerJdbc.update("update users set registration_no = 'SYN-MH-0001', qualification = 'MBBS, MD' where id = ?",
                DOCTOR_A);
        ownerJdbc.update("update users set registration_no = 'SYN-MH-0002' where id = ?", DOCTOR_A2);
        ownerJdbc.update("update users set registration_no = 'SYN-KA-0001' where id = ?", DOCTOR_B);
        ownerJdbc.update("update clinics set prescription_footer = 'Synthetic footer text' where id = ?", CLINIC_A);

        doctorA = tokenFor(DOCTOR_A_PHONE);
        doctorA2 = tokenFor(DOCTOR_A2_PHONE);
        receptionistA = tokenFor(RECEPTIONIST_A_PHONE);
        doctorB = tokenFor(DOCTOR_B_PHONE);

        asha = registerPatient(receptionistA, "Asha Synthetic", "0000000111");
        visit = book(receptionistA, asha, DOCTOR_A, "10:15");
        act(receptionistA, visit, "check-in");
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

    private ResultActions create(String token, String appointmentId) throws Exception {
        return mockMvc.perform(post(PRESCRIPTIONS)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"appointmentId\":\"" + appointmentId + "\"}"));
    }

    private String draft() throws Exception {
        return json(create(doctorA, visit).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private static Map<String, Object> medicine(int n) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("medicineName", "Synthetic Medicine " + n);
        item.put("dosage", n + "00 mg");
        item.put("frequency", "1-0-1");
        item.put("duration", (n + 2) + " days");
        item.put("instructions", "After food");
        return item;
    }

    private static Map<String, Object> draftContent(long version, String diagnosis, List<Map<String, Object>> items) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", version);
        body.put("vitals", Map.of("bloodPressure", "120/80", "pulse", "72"));
        body.put("complaints", "Fever and body ache since last night");
        body.put("diagnosis", diagnosis);
        body.put("advice", "Rest and plenty of fluids.");
        body.put("items", items);
        return body;
    }

    private ResultActions save(String token, String id, Map<String, Object> body) throws Exception {
        return mockMvc.perform(put(PRESCRIPTIONS + "/" + id)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions sign(String token, String id, long version) throws Exception {
        return mockMvc.perform(post(PRESCRIPTIONS + "/" + id + "/sign")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version + "}"));
    }

    /** A draft with two medicines, saved and signed. Returns its id. */
    private String signedPrescription() throws Exception {
        String id = draft();
        JsonNode saved = json(save(doctorA, id, draftContent(0, "Viral fever", List.of(medicine(1), medicine(2))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        sign(doctorA, id, saved.get("version").asLong()).andExpect(status().isOk());
        return id;
    }

    private String pdfText(String token, String id) throws Exception {
        byte[] pdf = mockMvc.perform(get(PRESCRIPTIONS + "/" + id + "/pdf")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andReturn().getResponse().getContentAsByteArray();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document).replaceAll("\\s+", " ");
        }
    }

    private String statusInDatabase(String id) {
        return ownerJdbc.queryForObject("select status from prescriptions where id = ?::uuid", String.class, id);
    }

    // -- who may write -------------------------------------------------------

    @Nested
    class Authorisation {

        @Test
        void theDoctorOfTheVisitStartsADraftForThatPatient() throws Exception {
            create(doctorA, visit)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("DRAFT"))
                    .andExpect(jsonPath("$.appointmentId").value(visit))
                    .andExpect(jsonPath("$.visitDate").value(TODAY.toString()))
                    .andExpect(jsonPath("$.patient.fullName").value("Asha Synthetic"))
                    .andExpect(jsonPath("$.doctor.fullName").value("Dr. Test Alpha"))
                    .andExpect(jsonPath("$.doctor.registrationNo").value("SYN-MH-0001"))
                    .andExpect(jsonPath("$.items", hasSize(0)))
                    .andExpect(jsonPath("$.canEdit").value(true));

            Map<String, Object> row = ownerJdbc.queryForMap("select clinic_id, doctor_id from prescriptions");
            assertThat(row.get("clinic_id")).isEqualTo(CLINIC_A);
            assertThat(row.get("doctor_id")).isEqualTo(DOCTOR_A);
        }

        @Test
        void aReceptionistOrAnotherDoctorCannotStartOne() throws Exception {
            create(receptionistA, visit).andExpect(status().isForbidden());
            create(doctorA2, visit).andExpect(status().isForbidden());

            assertThat(ownerJdbc.queryForObject("select count(*) from prescriptions", Long.class)).isZero();
        }

        @Test
        void aVisitGetsOnePrescriptionAndOnlyOnceThePatientHasArrived() throws Exception {
            String booked = book(receptionistA, registerPatient(receptionistA, "Ravi Synthetic", "0000000112"),
                    DOCTOR_A, "11:00");
            create(doctorA, booked)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("VISIT_NOT_READY"));

            draft();
            create(doctorA, visit)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("PRESCRIPTION_EXISTS"));
        }

        @Test
        void onlyTheAuthorCanChangeSignOrDiscardADraft() throws Exception {
            String id = draft();

            save(doctorA2, id, draftContent(0, "Changed by a colleague", List.of())).andExpect(status().isForbidden());
            sign(doctorA2, id, 0).andExpect(status().isForbidden());
            mockMvc.perform(delete(PRESCRIPTIONS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(doctorA2)))
                    .andExpect(status().isForbidden());
            save(receptionistA, id, draftContent(0, "Changed at the desk", List.of())).andExpect(status().isForbidden());
            sign(receptionistA, id, 0).andExpect(status().isForbidden());

            assertThat(ownerJdbc.queryForObject(
                    "select diagnosis from prescriptions where id = ?::uuid", String.class, id)).isNull();
            assertThat(statusInDatabase(id)).isEqualTo("DRAFT");
        }

        @Test
        void draftsAreHiddenFromTheFrontDeskUntilSigned() throws Exception {
            String id = draft();

            mockMvc.perform(get(PRESCRIPTIONS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get(PRESCRIPTIONS + "/" + id + "/pdf")
                            .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get(PRESCRIPTIONS).param("patientId", asha)
                            .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(jsonPath("$", hasSize(0)));
            mockMvc.perform(get("/api/v1/appointments/" + visit + "/prescription")
                            .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.prescription").value(nullValue()))
                    .andExpect(jsonPath("$.canCreate").value(false));

            // A colleague can read the draft, but not edit it.
            mockMvc.perform(get(PRESCRIPTIONS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(doctorA2)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.canEdit").value(false));
        }

        @Test
        void theVisitEndpointSaysWhoMayStartThePrescription() throws Exception {
            mockMvc.perform(get("/api/v1/appointments/" + visit + "/prescription")
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                    .andExpect(jsonPath("$.canCreate").value(true))
                    .andExpect(jsonPath("$.prescription").value(nullValue()));
            mockMvc.perform(get("/api/v1/appointments/" + visit + "/prescription")
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorA2)))
                    .andExpect(jsonPath("$.canCreate").value(false))
                    .andExpect(jsonPath("$.cannotCreateReason")
                            .value("Only Dr. Test Alpha can write the prescription for this visit."));
        }

        @Test
        void everyEndpointRequiresAToken() throws Exception {
            String id = draft();

            mockMvc.perform(get(PRESCRIPTIONS + "/" + id)).andExpect(status().isUnauthorized());
            mockMvc.perform(get(PRESCRIPTIONS + "/" + id + "/pdf")).andExpect(status().isUnauthorized());
            mockMvc.perform(get(PRESCRIPTIONS).param("patientId", asha)).andExpect(status().isUnauthorized());
            mockMvc.perform(post(PRESCRIPTIONS).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
            mockMvc.perform(delete(PRESCRIPTIONS + "/" + id)).andExpect(status().isUnauthorized());
        }
    }

    // -- content and multiple medicines --------------------------------------

    @Nested
    class Content {

        @Test
        void savesDiagnosisNotesVitalsAndSeveralMedicinesInOrder() throws Exception {
            String id = draft();
            Map<String, Object> body = draftContent(0, "  Viral fever ", List.of(medicine(3), medicine(1), medicine(2)));
            body.put("followUpDate", TODAY.plusDays(7).toString());

            save(doctorA, id, body)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.diagnosis").value("Viral fever"))
                    .andExpect(jsonPath("$.complaints").value("Fever and body ache since last night"))
                    .andExpect(jsonPath("$.advice").value("Rest and plenty of fluids."))
                    .andExpect(jsonPath("$.vitals.bloodPressure").value("120/80"))
                    .andExpect(jsonPath("$.vitals.pulse").value("72"))
                    .andExpect(jsonPath("$.vitals.weight").value(nullValue()))
                    .andExpect(jsonPath("$.followUpDate").value(TODAY.plusDays(7).toString()))
                    .andExpect(jsonPath("$.items[*].medicineName",
                            contains("Synthetic Medicine 3", "Synthetic Medicine 1", "Synthetic Medicine 2")))
                    .andExpect(jsonPath("$.items[0].dosage").value("300 mg"))
                    .andExpect(jsonPath("$.items[0].frequency").value("1-0-1"))
                    .andExpect(jsonPath("$.items[0].duration").value("5 days"))
                    .andExpect(jsonPath("$.items[0].instructions").value("After food"))
                    .andExpect(jsonPath("$.version").value(1));

            assertThat(ownerJdbc.queryForList(
                    "select medicine_name from prescription_items order by sort_order", String.class))
                    .containsExactly("Synthetic Medicine 3", "Synthetic Medicine 1", "Synthetic Medicine 2");
        }

        @Test
        void savingAgainReplacesTheMedicineList() throws Exception {
            String id = draft();
            save(doctorA, id, draftContent(0, "Viral fever", List.of(medicine(1), medicine(2), medicine(3))))
                    .andExpect(status().isOk());

            save(doctorA, id, draftContent(1, "Viral fever", List.of(medicine(2))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].medicineName", contains("Synthetic Medicine 2")));

            assertThat(ownerJdbc.queryForObject("select count(*) from prescription_items", Long.class)).isEqualTo(1);
        }

        @Test
        void onlyWhatTheDoctorEnteredIsStored() throws Exception {
            String id = draft();
            Map<String, Object> bare = new LinkedHashMap<>();
            bare.put("medicineName", "Synthetic Medicine 9");

            save(doctorA, id, draftContent(0, "Viral fever", List.of(bare)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(1)))
                    .andExpect(jsonPath("$.items[0].dosage").value(nullValue()))
                    .andExpect(jsonPath("$.items[0].frequency").value(nullValue()))
                    .andExpect(jsonPath("$.items[0].duration").value(nullValue()))
                    .andExpect(jsonPath("$.items[0].instructions").value(nullValue()));

            // Nothing was added to any medicine catalogue, and nothing came from one.
            assertThat(ownerJdbc.queryForObject("select count(*) from medicine_catalog", Long.class)).isZero();
        }

        @Test
        void rejectsANamelessMedicineOverlongTextAndTooManyMedicines() throws Exception {
            String id = draft();

            Map<String, Object> nameless = new LinkedHashMap<>(medicine(1));
            nameless.put("medicineName", "  ");
            save(doctorA, id, draftContent(0, "Viral fever", List.of(nameless)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("items[0].medicineName"));

            save(doctorA, id, draftContent(0, "x".repeat(1001), List.of())).andExpect(status().isBadRequest());

            List<Map<String, Object>> many = new ArrayList<>();
            for (int n = 1; n <= 31; n++) {
                many.add(medicine(n));
            }
            save(doctorA, id, draftContent(0, "Viral fever", many)).andExpect(status().isBadRequest());

            Map<String, Object> pastFollowUp = draftContent(0, "Viral fever", List.of());
            pastFollowUp.put("followUpDate", TODAY.toString());
            save(doctorA, id, pastFollowUp)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("followUpDate"));

            assertThat(ownerJdbc.queryForObject("select count(*) from prescription_items", Long.class)).isZero();
        }

        @Test
        void aStaleSaveIsRefusedSoOneWindowCannotOverwriteAnother() throws Exception {
            String id = draft();
            save(doctorA, id, draftContent(0, "First window", List.of())).andExpect(status().isOk());

            save(doctorA, id, draftContent(0, "Second window, out of date", List.of()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("STALE"));
            assertThat(ownerJdbc.queryForObject(
                    "select diagnosis from prescriptions where id = ?::uuid", String.class, id))
                    .isEqualTo("First window");
        }
    }

    // -- signing and missing fields ------------------------------------------

    @Nested
    class Signing {

        @Test
        void signsACompletePrescription() throws Exception {
            String id = draft();
            save(doctorA, id, draftContent(0, "Viral fever", List.of(medicine(1)))).andExpect(status().isOk());

            sign(doctorA, id, 1)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("FINALIZED"))
                    .andExpect(jsonPath("$.signedAt").exists())
                    .andExpect(jsonPath("$.canEdit").value(false));
        }

        @Test
        void refusesToSignWithMissingFieldsAndListsAllOfThem() throws Exception {
            String id = draft();
            Map<String, Object> incomplete = new LinkedHashMap<>();
            incomplete.put("medicineName", "Synthetic Medicine 1");
            incomplete.put("dosage", "500 mg");
            Map<String, Object> body = draftContent(0, null, List.of(medicine(2), incomplete));
            save(doctorA, id, body).andExpect(status().isOk());

            sign(doctorA, id, 1)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[*].field",
                            containsInAnyOrder("diagnosis", "items[1].frequency", "items[1].duration")));
            assertThat(statusInDatabase(id)).isEqualTo("DRAFT");
        }

        @Test
        void anEmptyDraftCannotBeSigned() throws Exception {
            String id = draft();

            sign(doctorA, id, 0)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[*].field", contains("diagnosis")));
        }

        @Test
        void aDoctorWithoutARegistrationNumberCannotSign() throws Exception {
            ownerJdbc.update("update users set registration_no = null where id = ?", DOCTOR_A);
            String id = draft();
            save(doctorA, id, draftContent(0, "Viral fever", List.of())).andExpect(status().isOk());

            sign(doctorA, id, 1)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[*].field", contains("doctor.registrationNo")));
        }

        @Test
        void signingNeedsTheVersionThatWasReviewed() throws Exception {
            String id = draft();
            save(doctorA, id, draftContent(0, "Viral fever", List.of())).andExpect(status().isOk());

            sign(doctorA, id, 0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE"));
            assertThat(statusInDatabase(id)).isEqualTo("DRAFT");
        }
    }

    // -- immutability --------------------------------------------------------

    @Nested
    class AfterSigning {

        @Test
        void nobodyCanChangeSignAgainOrDiscardASignedPrescription() throws Exception {
            String id = signedPrescription();
            long version = ownerJdbc.queryForObject(
                    "select version from prescriptions where id = ?::uuid", Long.class, id);

            save(doctorA, id, draftContent(version, "Rewritten", List.of()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ALREADY_SIGNED"));
            sign(doctorA, id, version).andExpect(status().isConflict());
            mockMvc.perform(delete(PRESCRIPTIONS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                    .andExpect(status().isConflict());

            assertThat(ownerJdbc.queryForObject(
                    "select diagnosis from prescriptions where id = ?::uuid", String.class, id))
                    .isEqualTo("Viral fever");
            assertThat(ownerJdbc.queryForObject("select count(*) from prescription_items", Long.class)).isEqualTo(2);
        }

        @Test
        void theDatabaseItselfRefusesChangesToASignedPrescriptionAndItsMedicines() throws Exception {
            String id = signedPrescription();

            // Even the schema owner, bypassing the application entirely, is stopped by the trigger.
            assertThatThrownBy(() -> ownerJdbc.update(
                    "update prescriptions set diagnosis = 'Tampered' where id = ?::uuid", id))
                    .isInstanceOf(DataAccessException.class).hasMessageContaining("finalised");
            assertThatThrownBy(() -> ownerJdbc.update(
                    "update prescription_items set dosage = '9999 mg' where prescription_id = ?::uuid", id))
                    .isInstanceOf(DataAccessException.class).hasMessageContaining("finalised");
            assertThatThrownBy(() -> ownerJdbc.update("""
                    insert into prescription_items (clinic_id, prescription_id, medicine_name)
                    values (?, ?::uuid, 'Planted')
                    """, CLINIC_A, id))
                    .isInstanceOf(DataAccessException.class).hasMessageContaining("finalised");
            assertThatThrownBy(() -> ownerJdbc.update("delete from prescriptions where id = ?::uuid", id))
                    .isInstanceOf(DataAccessException.class).hasMessageContaining("finalised");
        }

        @Test
        void theFrontDeskCanReadAndPrintItOnceSigned() throws Exception {
            String id = signedPrescription();

            mockMvc.perform(get(PRESCRIPTIONS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("FINALIZED"))
                    .andExpect(jsonPath("$.canEdit").value(false));
            assertThat(pdfText(receptionistA, id)).contains("Signed electronically");
        }

        @Test
        void aDraftCanBeDiscardedByItsAuthorAndTheVisitCanBePrescribedAgain() throws Exception {
            String id = draft();
            save(doctorA, id, draftContent(0, "Viral fever", List.of(medicine(1)))).andExpect(status().isOk());

            mockMvc.perform(delete(PRESCRIPTIONS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                    .andExpect(status().isNoContent());

            assertThat(ownerJdbc.queryForObject("select count(*) from prescriptions", Long.class)).isZero();
            assertThat(ownerJdbc.queryForObject("select count(*) from prescription_items", Long.class)).isZero();
            create(doctorA, visit).andExpect(status().isCreated());
        }
    }

    // -- history and audit ---------------------------------------------------

    @Nested
    class HistoryAndAudit {

        @Test
        void thePatientsHistoryListsPrescriptionsNewestFirst() throws Exception {
            String signed = signedPrescription();

            mockMvc.perform(get(PRESCRIPTIONS).param("patientId", asha)
                            .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(1)))
                    .andExpect(jsonPath("$[0].id").value(signed))
                    .andExpect(jsonPath("$[0].status").value("FINALIZED"))
                    .andExpect(jsonPath("$[0].visitDate").value(TODAY.toString()))
                    .andExpect(jsonPath("$[0].doctorName").value("Dr. Test Alpha"))
                    .andExpect(jsonPath("$[0].diagnosis").value("Viral fever"))
                    .andExpect(jsonPath("$[0].medicineCount").value(2));
        }

        @Test
        void everyChangeIsRecordedWithWhoMadeItAndWhatChanged() throws Exception {
            String id = draft();
            save(doctorA, id, draftContent(0, "Viral fever", List.of(medicine(1)))).andExpect(status().isOk());
            save(doctorA, id, draftContent(1, "Viral fever with dehydration", List.of(medicine(1), medicine(2))))
                    .andExpect(status().isOk());
            sign(doctorA, id, 2).andExpect(status().isOk());

            List<Map<String, Object>> trail = ownerJdbc.queryForList("""
                    select action, user_id, clinic_id, old_value ->> 'diagnosis' as old_diagnosis,
                           new_value ->> 'diagnosis' as new_diagnosis,
                           jsonb_array_length(coalesce(new_value -> 'items', '[]'::jsonb)) as item_count
                    from audit_logs where entity_type = 'PRESCRIPTION' and entity_id = ?::uuid
                    order by created_at, action
                    """, id);

            assertThat(trail).extracting(row -> row.get("action")).containsExactlyInAnyOrder(
                    "PRESCRIPTION_CREATED", "PRESCRIPTION_UPDATED", "PRESCRIPTION_UPDATED", "PRESCRIPTION_SIGNED");
            assertThat(trail).allSatisfy(row -> {
                assertThat(row.get("user_id")).isEqualTo(DOCTOR_A);
                assertThat(row.get("clinic_id")).isEqualTo(CLINIC_A);
            });
            assertThat(trail).anySatisfy(row -> {
                assertThat(row.get("old_diagnosis")).isEqualTo("Viral fever");
                assertThat(row.get("new_diagnosis")).isEqualTo("Viral fever with dehydration");
                assertThat(row.get("item_count")).isEqualTo(2);
            });
        }

        @Test
        void aSaveThatChangesNothingAndARefusedAttemptLeaveNoAuditEntry() throws Exception {
            String id = draft();
            save(doctorA, id, draftContent(0, "Viral fever", List.of(medicine(1)))).andExpect(status().isOk());
            save(doctorA, id, draftContent(1, "Viral fever", List.of(medicine(1)))).andExpect(status().isOk());
            save(doctorA2, id, draftContent(2, "Not allowed", List.of())).andExpect(status().isForbidden());

            assertThat(ownerJdbc.queryForObject(
                    "select count(*) from audit_logs where action = 'PRESCRIPTION_UPDATED'", Long.class)).isEqualTo(1);
        }

        @Test
        void discardingADraftIsRecordedWithWhatItContained() throws Exception {
            String id = draft();
            save(doctorA, id, draftContent(0, "Viral fever", List.of(medicine(1)))).andExpect(status().isOk());
            mockMvc.perform(delete(PRESCRIPTIONS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                    .andExpect(status().isNoContent());

            assertThat(ownerJdbc.queryForObject("""
                    select old_value ->> 'diagnosis' from audit_logs
                    where action = 'PRESCRIPTION_DISCARDED' and entity_id = ?::uuid
                    """, String.class, id)).isEqualTo("Viral fever");
        }
    }

    // -- PDF -----------------------------------------------------------------

    @Nested
    class Pdf {

        @Test
        void theSignedPdfCarriesClinicDoctorPatientAndEveryMedicine() throws Exception {
            String id = signedPrescription();

            mockMvc.perform(get(PRESCRIPTIONS + "/" + id + "/pdf").header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                    .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                            "inline; filename=\"prescription-P-000001-" + TODAY + ".pdf\""))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

            String text = pdfText(doctorA, id);
            assertThat(text)
                    .contains("Synthetic Clinic A")
                    .contains("1 Synthetic Street")
                    .contains("Dr. Test Alpha")
                    .contains("MBBS, MD")
                    .contains("Reg. No. SYN-MH-0001")
                    .contains("Asha Synthetic")
                    .contains("P-000001")
                    .contains("Female")
                    .contains("Viral fever")
                    .contains("BP: 120/80")
                    .contains("Synthetic Medicine 1 100 mg 1-0-1 3 days After food")
                    .contains("Synthetic Medicine 2 200 mg 1-0-1 4 days After food")
                    .contains("Rest and plenty of fluids.")
                    .contains("Signed electronically on")
                    .contains("Synthetic footer text");
            assertThat(text).doesNotContain("DRAFT").doesNotContain("null");
        }

        @Test
        void aDraftPdfIsMarkedNotValidAndIsForDoctorsOnly() throws Exception {
            String id = draft();
            save(doctorA, id, draftContent(0, "Viral fever", List.of(medicine(1)))).andExpect(status().isOk());

            mockMvc.perform(get(PRESCRIPTIONS + "/" + id + "/pdf").header(HttpHeaders.AUTHORIZATION, bearer(doctorA)))
                    .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                            "inline; filename=\"prescription-P-000001-" + TODAY + "-draft.pdf\""));
            assertThat(pdfText(doctorA, id)).contains("DRAFT - NOT SIGNED - NOT VALID FOR DISPENSING")
                    .contains("Not signed").doesNotContain("Signed electronically");
        }

        @Test
        void aPrescriptionWithManyMedicinesPrintsThemAll() throws Exception {
            String id = draft();
            List<Map<String, Object>> thirty = new ArrayList<>();
            for (int n = 1; n <= 30; n++) {
                thirty.add(medicine(n));
            }
            save(doctorA, id, draftContent(0, "Viral fever", thirty)).andExpect(status().isOk());
            sign(doctorA, id, 1).andExpect(status().isOk());

            String text = pdfText(doctorA, id);

            for (int n = 1; n <= 30; n++) {
                assertThat(text).contains("Synthetic Medicine " + n + " " + n + "00 mg");
            }
            assertThat(text).contains("Page 2 of 2");
        }
    }

    // -- clinic isolation ----------------------------------------------------

    @Nested
    class ClinicIsolation {

        @Test
        void anotherClinicCannotReadListPrintOrChangeAPrescription() throws Exception {
            String id = signedPrescription();

            mockMvc.perform(get(PRESCRIPTIONS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get(PRESCRIPTIONS + "/" + id + "/pdf").header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get(PRESCRIPTIONS).param("patientId", asha)
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(0)));
            mockMvc.perform(get("/api/v1/appointments/" + visit + "/prescription")
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                    .andExpect(status().isNotFound());
        }

        @Test
        void anotherClinicsDoctorCannotStartOrEditADraft() throws Exception {
            create(doctorB, visit).andExpect(status().isNotFound());

            String id = draft();
            save(doctorB, id, draftContent(0, "From another clinic", List.of())).andExpect(status().isNotFound());
            sign(doctorB, id, 0).andExpect(status().isNotFound());
            mockMvc.perform(delete(PRESCRIPTIONS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                    .andExpect(status().isNotFound());

            assertThat(ownerJdbc.queryForObject(
                    "select diagnosis from prescriptions where id = ?::uuid", String.class, id)).isNull();
        }

        @Test
        void eachClinicPrintsItsOwnLetterhead() throws Exception {
            String patientB = registerPatient(doctorB, "Beta Synthetic", "0000000211");
            String visitB = book(doctorB, patientB, DOCTOR_B, "10:15");
            act(doctorB, visitB, "check-in");
            String idB = json(create(doctorB, visitB).andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString()).get("id").asText();
            save(doctorB, idB, draftContent(0, "Synthetic diagnosis B", List.of())).andExpect(status().isOk());
            sign(doctorB, idB, 1).andExpect(status().isOk());
            String idA = signedPrescription();

            assertThat(pdfText(doctorB, idB)).contains("Synthetic Clinic B").contains("Dr. Test Beta")
                    .contains("Reg. No. SYN-KA-0001").contains("Beta Synthetic")
                    .doesNotContain("Synthetic Clinic A").doesNotContain("Asha Synthetic");
            assertThat(pdfText(doctorA, idA)).contains("Synthetic Clinic A").doesNotContain("Synthetic Clinic B");
        }
    }
}
