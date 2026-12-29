package com.clinicpilot.onlinebooking;

import static com.clinicpilot.support.TestClockConfig.TODAY;
import static com.clinicpilot.support.TestClockConfig.TOMORROW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.clinicpilot.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Online booking against the real PostgreSQL schema: the public page, the
 * private link and the front desk. Doctors work 09:00-13:00 every day in
 * 15-minute slots, and it is 10:00 on {@code TODAY}. All data is synthetic.
 */
class OnlineBookingIntegrationTest extends IntegrationTestBase {

    private static final String PUBLIC = "/api/v1/public/booking/";
    private static final String MANAGE = "/api/v1/public/bookings/";
    private static final String DESK = "/api/v1/online-booking";

    private String ownerA;
    private String receptionistA;
    private String ownerB;
    private String link;

    @BeforeEach
    void arrange() throws Exception {
        for (int weekday = 1; weekday <= 7; weekday++) {
            for (Object[] doctor : new Object[][] {{CLINIC_A, DOCTOR_A}, {CLINIC_B, DOCTOR_B}}) {
                ownerJdbc.update("""
                        insert into doctor_schedules (clinic_id, doctor_id, weekday, start_time, end_time, slot_minutes)
                        values (?, ?, ?, '09:00', '13:00', 15)
                        """, doctor[0], doctor[1], weekday);
            }
        }
        ownerA = tokenFor(DOCTOR_A_PHONE);
        receptionistA = tokenFor(RECEPTIONIST_A_PHONE);
        ownerB = tokenFor(DOCTOR_B_PHONE);
        link = linkFor(ownerA);
        settings(ownerA, true, 30, 60).andExpect(status().isOk());
    }

    // -- helpers ---------------------------------------------------------------

    private String linkFor(String owner) throws Exception {
        return read(as(owner, post("/api/v1/self-registration/link"))).get("token").asText();
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private JsonNode read(ResultActions result) throws Exception {
        return json(result.andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions settings(String token, boolean enabled, int days, int notice) throws Exception {
        return as(token, put(DESK + "/settings").contentType(MediaType.APPLICATION_JSON).content(
                "{\"enabled\":" + enabled + ",\"maxDaysAhead\":" + days + ",\"minNoticeMinutes\":" + notice + "}"));
    }

    private static Map<String, Object> booking(String name, String phone, LocalDate date, String time) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fullName", name);
        body.put("phone", phone);
        body.put("gender", "FEMALE");
        body.put("doctorId", DOCTOR_A.toString());
        body.put("date", date.toString());
        body.put("time", time);
        body.put("whatsappOptIn", false);
        body.put("fromQr", false);
        return body;
    }

    private ResultActions send(String url, Map<String, ?> body) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions bookOnline(Map<String, Object> body) throws Exception {
        return send(PUBLIC + link, body);
    }

    /** Books for Asha tomorrow at 10:15 and returns her private link's token. */
    private String ashaBooks() throws Exception {
        return read(bookOnline(booking("Asha Synthetic", "0000000111", TOMORROW, "10:15"))).get("manageToken").asText();
    }

    private JsonNode desk(String token) throws Exception {
        return read(as(token, get(DESK + "/desk")));
    }

    private ResultActions deskBooks(String patientId, LocalDate date, String time) throws Exception {
        return as(receptionistA, post("/api/v1/appointments").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("patientId", patientId, "doctorId", DOCTOR_A,
                        "type", "SCHEDULED", "appointmentDate", date.toString(), "slotTime", time))));
    }

    private String register(String name, String phone) throws Exception {
        return read(as(receptionistA, post("/api/v1/patients").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("fullName", name, "phone", phone, "gender", "FEMALE",
                        "whatsappOptIn", false))))).get("id").asText();
    }

    private int count(String sql, Object... args) {
        return ownerJdbc.queryForObject(sql, Integer.class, args);
    }

    // -- the page --------------------------------------------------------------

    @Test
    void thePageShowsTheClinicItsDoctorsAndOnlyFreeTimes() throws Exception {
        ashaBooks();

        mockMvc.perform(get(PUBLIC + link)).andExpect(status().isOk())
                .andExpect(jsonPath("$.clinicName").value("Synthetic Clinic A"))
                .andExpect(jsonPath("$.doctors", hasSize(2)))
                .andExpect(jsonPath("$.doctors[0].registrationNo").doesNotExist())
                .andExpect(jsonPath("$.doctors[0].phone").doesNotExist());
        String free = mockMvc.perform(get(PUBLIC + link + "/doctors/" + DOCTOR_A + "/free-times"))
                .andExpect(status().isOk())
                // 10:00 now, with an hour's notice: today starts at 11:00.
                .andExpect(jsonPath("$[0].date").value(TODAY.toString()))
                .andExpect(jsonPath("$[0].times[0]").value("11:00:00"))
                .andExpect(jsonPath("$[1].times", hasSize(15)))
                .andExpect(jsonPath("$[1].times", not(hasItem("10:15:00"))))
                .andExpect(jsonPath("$", hasSize(31)))
                .andReturn().getResponse().getContentAsString();
        assertThat(free).doesNotContain("Asha").doesNotContain("0000000111");
    }

    @Test
    void itIsOffUntilTheOwnerSwitchesItOnAndOtherClinicsDoctorsAreUnknown() throws Exception {
        String linkB = linkFor(ownerB);
        mockMvc.perform(get(PUBLIC + linkB)).andExpect(status().isNotFound());
        send(PUBLIC + linkB, booking("Asha Synthetic", "0000000111", TOMORROW, "10:15"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/public/registration/" + linkB))
                .andExpect(jsonPath("$.bookingEnabled").value(false));
        mockMvc.perform(get("/api/v1/public/registration/" + link))
                .andExpect(jsonPath("$.bookingEnabled").value(true));

        settings(receptionistA, false, 30, 60).andExpect(status().isForbidden());
        settings(tokenFor(DOCTOR_A2_PHONE), false, 30, 60).andExpect(status().isForbidden());
        settings(ownerA, true, 91, 60).andExpect(status().isBadRequest());

        mockMvc.perform(get(PUBLIC + "x".repeat(40))).andExpect(status().isNotFound());
        mockMvc.perform(get(PUBLIC + link + "/doctors/" + DOCTOR_B + "/free-times")).andExpect(status().isNotFound());
        Map<String, Object> wrongDoctor = booking("Asha Synthetic", "0000000111", TOMORROW, "10:15");
        wrongDoctor.put("doctorId", DOCTOR_B.toString());
        bookOnline(wrongDoctor).andExpect(status().isNotFound());
        assertThat(count("select count(*) from appointments")).isZero();
        assertThat(count("select count(*) from patients")).isZero();
    }

    // -- booking ---------------------------------------------------------------

    @Test
    void aBookingCreatesTheAppointmentAndTheDeskSeesWhereItCameFrom() throws Exception {
        Map<String, Object> body = booking("  Asha   Synthetic ", "0000000111", TOMORROW, "10:15");
        body.put("fromQr", true);
        String response = bookOnline(body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.manageToken").isNotEmpty())
                .andExpect(jsonPath("$.booking.doctorName").value("Dr. Test Alpha"))
                .andExpect(jsonPath("$.booking.time").value("10:15:00"))
                .andExpect(jsonPath("$.booking.status").value("BOOKED"))
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("Asha").doesNotContain("0000000111");
        bookOnline(booking("Ravi Synthetic", "0000000112", TOMORROW, "10:30")).andExpect(status().isCreated());
        deskBooks(register("Meena Synthetic", "0000000113"), TOMORROW, "10:45").andExpect(status().isCreated());

        as(receptionistA, get("/api/v1/appointments").param("date", TOMORROW.toString()))
                .andExpect(jsonPath("$[0].source").value("QR"))
                .andExpect(jsonPath("$[0].patient.fullName").value("Asha Synthetic"))
                .andExpect(jsonPath("$[1].source").value("DIRECT_LINK"))
                .andExpect(jsonPath("$[2].source").value("RECEPTION"));
        assertThat(desk(receptionistA).get("bookings")).hasSize(2);
        assertThat(desk(ownerB).get("bookings")).isEmpty();
        assertThat(count("""
                select count(*) from audit_logs where action in ('APPOINTMENT_BOOKED', 'PATIENT_CREATED')
                and user_id is null and clinic_id = ?
                """, CLINIC_A)).isEqualTo(4);
        // The private link's secret is not kept.
        String secret = json(response).get("manageToken").asText();
        assertThat(count("select count(*) from online_bookings where manage_token_hash = ?", secret)).isZero();
    }

    @Test
    void aKnownPatientIsReusedAndLeftUnchanged() throws Exception {
        String asha = register("Asha Synthetic", "0000000111");
        Map<String, Object> body = booking("asha synthetic", "0000000111", TOMORROW, "10:15");
        body.put("whatsappOptIn", true);
        bookOnline(body).andExpect(status().isCreated());

        assertThat(count("select count(*) from patients")).isEqualTo(1);
        assertThat(count("select count(*) from appointments where patient_id = ?::uuid", asha)).isEqualTo(1);
        assertThat(count("select count(*) from patients where whatsapp_opt_in")).isZero();
    }

    @Test
    void withOnePatientPerNumberTheDeskSeesTheNameThatWasTyped() throws Exception {
        ownerJdbc.update("update clinics set patient_duplicate_policy = 'PHONE' where id = ?", CLINIC_A);
        register("Asha Synthetic", "0000000111");
        bookOnline(booking("Kiran Synthetic", "0000000111", TOMORROW, "10:15")).andExpect(status().isCreated());

        assertThat(count("select count(*) from patients")).isEqualTo(1);
        JsonNode row = desk(receptionistA).get("bookings").get(0);
        assertThat(row.get("patientName").asText()).isEqualTo("Asha Synthetic");
        assertThat(row.get("bookedName").asText()).isEqualTo("Kiran Synthetic");
    }

    @Test
    void theServerChecksEveryFieldAndTheTime() throws Exception {
        bookOnline(Map.of()).andExpect(status().isBadRequest());
        bookOnline(booking("Asha Synthetic", "12345", TOMORROW, "10:15")).andExpect(status().isBadRequest());
        bookOnline(booking("Asha Synthetic", "0000000111", TOMORROW, "10:20")).andExpect(status().isBadRequest());
        bookOnline(booking("Asha Synthetic", "0000000111", TOMORROW, "14:00")).andExpect(status().isBadRequest());
        bookOnline(booking("Asha Synthetic", "0000000111", TODAY.minusDays(1), "10:15")).andExpect(status().isBadRequest());
        bookOnline(booking("Asha Synthetic", "0000000111", TODAY, "10:45")).andExpect(status().isBadRequest());
        bookOnline(booking("Asha Synthetic", "0000000111", TODAY.plusDays(31), "10:15"))
                .andExpect(status().isBadRequest());

        assertThat(count("select count(*) from appointments")).isZero();
        // A refused booking leaves no patient behind either.
        assertThat(count("select count(*) from patients")).isZero();
    }

    @Test
    void aTakenTimeIsRefusedWithoutSayingWhoHasIt() throws Exception {
        ashaBooks();
        String body = bookOnline(booking("Ravi Synthetic", "0000000112", TOMORROW, "10:15"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SLOT_TAKEN"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("Asha");
        assertThat(count("select count(*) from patients")).isEqualTo(1);
    }

    @Test
    void onlyOneOfManySimultaneousBookingsGetsTheSlotOnlineOrAtTheDesk() throws Exception {
        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            String online = "00000004" + String.format("%02d", i);
            String atDesk = register("Desk Synthetic " + i, "00000005" + String.format("%02d", i));
            String name = "Online Synthetic " + i;
            calls.add(() -> bookOnline(booking(name, online, TOMORROW, "10:15")).andReturn().getResponse().getStatus());
            calls.add(() -> deskBooks(atDesk, TOMORROW, "10:15").andReturn().getResponse().getStatus());
        }
        List<Integer> statuses = together(calls);

        assertThat(statuses).containsOnly(201, 409);
        assertThat(statuses).filteredOn(code -> code == 201).hasSize(1);
        assertThat(count("select count(*) from appointments")).isEqualTo(1);
    }

    private static List<Integer> together(List<Callable<Integer>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> call : calls) {
                futures.add(pool.submit(() -> {
                    go.await();
                    return call.call();
                }));
            }
            go.countDown();
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void theDatabaseItselfRefusesASecondBookingOfASlot() throws Exception {
        ashaBooks();
        assertThatThrownBy(() -> ownerJdbc.update("""
                insert into appointments (clinic_id, patient_id, doctor_id, appointment_date, slot_time, type, booking_source)
                select clinic_id, patient_id, doctor_id, appointment_date, slot_time, type, 'QR' from appointments
                """)).isInstanceOf(DuplicateKeyException.class);
    }

    // -- spam and privacy ------------------------------------------------------

    @Test
    void refusalsForANumberReadTheSameWhateverTheReason() throws Exception {
        ashaBooks();
        // Already booked with this doctor that day.
        String duplicate = bookOnline(booking("Asha Synthetic", "0000000111", TOMORROW, "11:15"))
                .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
        // Too many upcoming bookings on one number.
        for (int i = 2; i <= 3; i++) {
            bookOnline(booking("Asha Synthetic", "0000000111", TODAY.plusDays(i), "10:15")).andExpect(status().isCreated());
        }
        String limit = bookOnline(booking("Asha Synthetic", "0000000111", TODAY.plusDays(4), "10:15"))
                .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();

        assertThat(duplicate).isEqualTo(limit).contains(PublicBookingService.REFUSED).doesNotContain("Asha");
        // Another number is not affected.
        bookOnline(booking("Ravi Synthetic", "0000000112", TODAY.plusDays(4), "10:15")).andExpect(status().isCreated());
    }

    @Test
    void cancellingDoesNotResetTheDailyLimitAndTheClinicHasAnHourlyOne() throws Exception {
        for (int i = 1; i <= PublicBookingService.MAX_PER_PHONE_PER_DAY; i++) {
            bookOnline(booking("Asha Synthetic", "0000000111", TODAY.plusDays(i), "10:15")).andExpect(status().isCreated());
            ownerJdbc.update("update appointments set status = 'CANCELLED', cancelled_at = now()");
        }
        bookOnline(booking("Asha Synthetic", "0000000111", TODAY.plusDays(8), "10:15")).andExpect(status().isConflict());

        String patient = register("Crowd Synthetic", "0000000300");
        for (int i = 0; i < PublicBookingService.MAX_PER_CLINIC_PER_HOUR; i++) {
            UUID appointment = UUID.randomUUID();
            ownerJdbc.update("""
                    insert into appointments (id, clinic_id, patient_id, doctor_id, appointment_date, slot_time, type)
                    values (?, ?, ?::uuid, ?, ?, '09:00', 'SCHEDULED')
                    """, appointment, CLINIC_A, patient, DOCTOR_A, Date.valueOf(TODAY.plusDays(100 + i)));
            ownerJdbc.update("""
                    insert into online_bookings (clinic_id, appointment_id, booked_name, booked_phone, manage_token_hash)
                    values (?, ?, 'Crowd Synthetic', '+910000000300', encode(sha256(?::bytea), 'hex'))
                    """, CLINIC_A, appointment, "crowd-" + i);
        }
        bookOnline(booking("Ravi Synthetic", "0000000112", TOMORROW, "10:15")).andExpect(status().isTooManyRequests());
    }

    @Test
    void aFilledInHiddenFieldIsRefused() throws Exception {
        Map<String, Object> body = booking("Asha Synthetic", "0000000111", TOMORROW, "10:15");
        body.put("leaveBlank", "https://spam.example");
        bookOnline(body).andExpect(status().isConflict());
        assertThat(count("select count(*) from appointments")).isZero();
    }

    // -- the private link ------------------------------------------------------

    @Test
    void thePrivateLinkShowsTheBookingWithoutThePatient() throws Exception {
        String manage = ashaBooks();
        String body = mockMvc.perform(get(MANAGE + manage)).andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value(TOMORROW.toString()))
                .andExpect(jsonPath("$.canRequestChange").value(true))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("Asha").doesNotContain("0000000111");
        mockMvc.perform(get(MANAGE + manage + "x")).andExpect(status().isNotFound());
    }

    @Test
    void thePrivateLinkShowsThePlaceInTodaysQueueInNumbersOnly() throws Exception {
        String asha = read(bookOnline(booking("Asha Synthetic", "0000000111", TODAY, "12:15")))
                .get("manageToken").asText();
        mockMvc.perform(get(MANAGE + asha)).andExpect(status().isOk()).andExpect(jsonPath("$.queue").doesNotExist());

        String first = read(deskBooks(register("Ravi Synthetic", "0000000112"), TODAY, "11:00")).get("id").asText();
        String second = read(deskBooks(register("Chitra Synthetic", "0000000113"), TODAY, "11:15")).get("id").asText();
        String mine = ownerJdbc.queryForObject("select appointment_id::text from online_bookings", String.class);
        String after = read(deskBooks(register("Dev Synthetic", "0000000114"), TODAY, "11:30")).get("id").asText();
        for (String visit : List.of(first, second, mine, after)) {
            as(receptionistA, post("/api/v1/appointments/" + visit + "/check-in")).andExpect(status().isOk());
        }
        mockMvc.perform(get(MANAGE + asha)).andExpect(jsonPath("$.queue.token").value(3))
                .andExpect(jsonPath("$.queue.ahead").value(2)).andExpect(jsonPath("$.queue.nowSeeing").doesNotExist());

        as(ownerA, post("/api/v1/appointments/" + first + "/start")).andExpect(status().isOk());
        String page = mockMvc.perform(get(MANAGE + asha)).andExpect(jsonPath("$.queue.ahead").value(1))
                .andExpect(jsonPath("$.queue.nowSeeing").value(1)).andReturn().getResponse().getContentAsString();
        assertThat(page).doesNotContain("Ravi", "Chitra", "Dev", "Asha");
    }

    @Test
    void aCancellationWaitsForTheDeskToAccept() throws Exception {
        String manage = ashaBooks();
        send(MANAGE + manage + "/cancel-request", Map.of("note", "Travelling")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BOOKED"))
                .andExpect(jsonPath("$.canRequestChange").value(false))
                .andExpect(jsonPath("$.lastRequest.status").value("PENDING"));
        send(MANAGE + manage + "/cancel-request", Map.of()).andExpect(status().isConflict());

        JsonNode request = desk(receptionistA).get("requests").get(0);
        assertThat(request.get("type").asText()).isEqualTo("CANCEL");
        assertThat(request.get("note").asText()).isEqualTo("Travelling");
        assertThat(desk(ownerB).get("requests")).isEmpty();
        String accept = DESK + "/requests/" + request.get("id").asText() + "/accept";
        as(ownerB, post(accept)).andExpect(status().isNotFound());
        mockMvc.perform(post(accept)).andExpect(status().isUnauthorized());
        as(receptionistA, post(accept)).andExpect(status().isNoContent());
        as(receptionistA, post(accept)).andExpect(status().isNotFound());

        mockMvc.perform(get(MANAGE + manage)).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.lastRequest.status").value("ACCEPTED"));
        // The time is free again.
        bookOnline(booking("Ravi Synthetic", "0000000112", TOMORROW, "10:15")).andExpect(status().isCreated());
        assertThat(count("select count(*) from audit_logs where action like 'BOOKING_CHANGE_%'")).isEqualTo(2);
    }

    @Test
    void anAcceptedMoveBooksTheNewTimeAndThePrivateLinkFollowsIt() throws Exception {
        String manage = ashaBooks();
        LocalDate newDate = TODAY.plusDays(5);
        send(MANAGE + manage + "/reschedule-request", Map.of("date", newDate.toString(), "time", "11:30"))
                .andExpect(status().isOk());
        String id = desk(receptionistA).get("requests").get(0).get("id").asText();
        as(receptionistA, post(DESK + "/requests/" + id + "/accept")).andExpect(status().isNoContent());

        mockMvc.perform(get(MANAGE + manage)).andExpect(jsonPath("$.status").value("BOOKED"))
                .andExpect(jsonPath("$.date").value(newDate.toString()))
                .andExpect(jsonPath("$.time").value("11:30:00"))
                .andExpect(jsonPath("$.canRequestChange").value(true));
        assertThat(count("select count(*) from appointments where status = 'CANCELLED'")).isEqualTo(1);
        assertThat(count("""
                select count(*) from appointments where status = 'BOOKED' and booking_source = 'DIRECT_LINK'
                """)).isEqualTo(1);
    }

    @Test
    void ifTheNewTimeHasGoneTheOldAppointmentStandsAndTheDeskCanDecline() throws Exception {
        String manage = ashaBooks();
        send(MANAGE + manage + "/reschedule-request", Map.of("date", TODAY.plusDays(5).toString(), "time", "11:30"))
                .andExpect(status().isOk());
        deskBooks(register("Meena Synthetic", "0000000113"), TODAY.plusDays(5), "11:30").andExpect(status().isCreated());
        String id = desk(receptionistA).get("requests").get(0).get("id").asText();

        as(receptionistA, post(DESK + "/requests/" + id + "/accept")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_TAKEN"));
        mockMvc.perform(get(MANAGE + manage)).andExpect(jsonPath("$.status").value("BOOKED"))
                .andExpect(jsonPath("$.date").value(TOMORROW.toString()));
        as(receptionistA, post(DESK + "/requests/" + id + "/decline")).andExpect(status().isNoContent());
        mockMvc.perform(get(MANAGE + manage)).andExpect(jsonPath("$.lastRequest.status").value("DECLINED"))
                .andExpect(jsonPath("$.canRequestChange").value(true));
        // A time that is not free cannot even be asked for.
        send(MANAGE + manage + "/reschedule-request", Map.of("date", TODAY.plusDays(5).toString(), "time", "11:30"))
                .andExpect(status().isConflict());
    }

    // -- find a doctor ---------------------------------------------------------

    private ResultActions list(String token, boolean enabled, boolean listed) throws Exception {
        return as(token, put(DESK + "/settings").contentType(MediaType.APPLICATION_JSON).content(
                "{\"enabled\":" + enabled + ",\"maxDaysAhead\":30,\"minNoticeMinutes\":60,\"listed\":" + listed + "}"));
    }

    private JsonNode find(String text) throws Exception {
        return read(mockMvc.perform(get("/api/v1/public/doctors").param("q", text)));
    }

    @Test
    void onlyClinicsThatChooseToBeListedCanBeFound() throws Exception {
        linkFor(ownerB);
        settings(ownerB, true, 30, 60).andExpect(status().isOk());
        assertThat(find("")).as("booking on, but not listed").isEmpty();

        list(receptionistA, true, true).andExpect(status().isForbidden());
        list(tokenFor(DOCTOR_A2_PHONE), true, true).andExpect(status().isForbidden());
        list(ownerA, true, true).andExpect(status().isOk()).andExpect(jsonPath("$.listed").value(true));
        assertThat(find("").findValuesAsText("id")).contains(DOCTOR_A.toString()).doesNotContain(DOCTOR_B.toString());
        assertThat(find("").findValuesAsText("slug")).containsExactly("test-alpha", "test-alpha-two");
        assertThat(find("").toString()).doesNotContain(link);

        list(ownerA, false, true).andExpect(status().isOk());
        assertThat(find("")).as("booking off").isEmpty();
    }

    @Test
    void aListedDoctorIsFoundByEveryWordTypedAndShowsNoPrivateDetails() throws Exception {
        list(ownerA, true, true).andExpect(status().isOk());
        ownerJdbc.update("update users set specialization = 'Dermatology', email = 'private@example.test' where id = ?",
                DOCTOR_A);
        ownerJdbc.update("update clinics set city = 'Nashik' where id = ?", CLINIC_A);

        assertThat(find("dermat, NASHIK").findValuesAsText("id")).containsExactly(DOCTOR_A.toString());
        assertThat(find("dermat pune")).isEmpty();
        assertThat(find("%")).as("not a wildcard").isEmpty();
        assertThat(find("x".repeat(5000))).isEmpty();
        assertThat(find("nashik").toString()).doesNotContain("private@example.test").doesNotContain("+91");

        ownerJdbc.update("update users set active = false where id = ?", DOCTOR_A);
        assertThat(find("dermat")).isEmpty();
        ownerJdbc.update("update clinics set status = 'SUSPENDED' where id = ?", CLINIC_A);
        assertThat(find("")).isEmpty();
    }

    @Test
    void choosingASpecialityFindsTheWaysClinicsWriteItAndNothingElse() throws Exception {
        list(ownerA, true, true).andExpect(status().isOk());
        // The other doctor's clinic address must not count as a speciality.
        ownerJdbc.update("update clinics set address_line1 = '1 Dental College Road' where id = ?", CLINIC_A);
        for (String[] written : new String[][] {{"Dental Surgery", "dentist"}, {"Orthodontics", "dentist"},
                {"General Medicine", "general-physician"}, {"Paediatrics", "pediatrician"},
                {"Skin and Hair", "dermatologist"}}) {
            ownerJdbc.update("update users set specialization = ? where id = ?", written[0], DOCTOR_A);
            for (String choice : List.of("dentist", "general-physician", "pediatrician", "dermatologist")) {
                List<String> ids = read(mockMvc.perform(get("/api/v1/public/doctors").param("speciality", choice)))
                        .findValuesAsText("id");
                assertThat(ids).as(written[0] + " under " + choice)
                        .isEqualTo(choice.equals(written[1]) ? List.of(DOCTOR_A.toString()) : List.of());
            }
        }
        // Together with a search, both must match.
        assertThat(read(mockMvc.perform(get("/api/v1/public/doctors").param("speciality", "dermatologist")
                .param("q", "nowhere")))).isEmpty();
        mockMvc.perform(get("/api/v1/public/doctors").param("speciality", "wizard")).andExpect(status().isNotFound());
    }

    @Test
    void aDoctorsPageLeadsToABookingAndExistsOnlyWhileTheClinicIsListed() throws Exception {
        String page = "/api/v1/public/doctors/test-alpha";
        mockMvc.perform(get(page)).andExpect(status().isNotFound());
        list(ownerA, true, true).andExpect(status().isOk());

        JsonNode doctor = read(mockMvc.perform(get(page)));
        assertThat(doctor.get("id").asText()).isEqualTo(DOCTOR_A.toString());
        assertThat(doctor.get("hours")).hasSize(7);
        assertThat(doctor.toString()).doesNotContain(DOCTOR_A_PHONE).doesNotContain("clinicId");
        send(PUBLIC + doctor.get("bookingToken").asText(), booking("Asha Synthetic", "0000000111", TOMORROW, "10:15"))
                .andExpect(status().isCreated());

        // A replaced clinic code does not break the doctor's printed code.
        String replaced = linkFor(ownerA);
        assertThat(replaced).isNotEqualTo(link);
        assertThat(read(mockMvc.perform(get(page))).get("bookingToken").asText()).isEqualTo(replaced);

        list(ownerA, true, false).andExpect(status().isOk());
        mockMvc.perform(get(page)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/public/doctors/no-such-doctor")).andExpect(status().isNotFound());
    }

    @Test
    void everyNewDoctorGetsAnAddressOfTheirOwn() throws Exception {
        String[] names = {"DR. Test  Alpha", "Dr Test Alpha", "\u0921\u0949 \u0906\u0936\u093e", "Drishti O'Neil", "Test Alpha 3"};
        String[] slugs = {"test-alpha-2", "test-alpha-3", "doctor", "drishti-o-neil", "test-alpha-3-2"};
        for (int i = 0; i < names.length; i++) {
            UUID id = UUID.randomUUID();
            ownerJdbc.update("""
                    insert into users (id, clinic_id, full_name, phone, password_hash, role)
                    values (?, ?, ?, ?, 'x', 'DOCTOR')
                    """, id, CLINIC_B, names[i], "+91000000090" + i);
            assertThat(ownerJdbc.queryForObject("select slug from doctor_pages where doctor_id = ?", String.class, id))
                    .isEqualTo(slugs[i]);
        }
        JsonNode own = read(as(receptionistA, get(DESK + "/doctor-pages")));
        assertThat(own.findValuesAsText("slug")).containsExactly("test-alpha", "test-alpha-two");
    }

    // -- the tables ------------------------------------------------------------

    @Test
    void theNewTablesAreIsolatedByClinicAndCannotBeDeletedFrom() {
        for (String table : List.of("booking_settings", "online_bookings", "booking_change_requests", "doctor_pages")) {
            assertThat(ownerJdbc.queryForObject("select relrowsecurity from pg_class where relname = ?",
                    Boolean.class, table)).as(table).isTrue();
            assertThat(ownerJdbc.queryForObject("select has_table_privilege('clinicpilot_app', ?, 'DELETE')",
                    Boolean.class, table)).as(table).isFalse();
        }
    }
}
