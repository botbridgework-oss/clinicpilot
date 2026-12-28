package com.clinicpilot.appointment;

import static com.clinicpilot.support.TestClockConfig.TODAY;
import static com.clinicpilot.support.TestClockConfig.TOMORROW;
import static com.clinicpilot.support.TestClockConfig.YESTERDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.clinicpilot.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * End-to-end tests of appointments and the queue against the real PostgreSQL
 * schema. The clock is frozen at 10:00 on {@code TODAY} (see TestClockConfig).
 * All data is synthetic.
 */
class AppointmentApiIntegrationTest extends IntegrationTestBase {

    private static final String APPOINTMENTS = "/api/v1/appointments";

    private String doctorA;
    private String receptionistA;
    private String doctorA2;
    private String doctorB;

    private String asha;
    private String ravi;
    private String meena;
    private String patientOfB;

    @BeforeEach
    void arrange() throws Exception {
        // Doctor A and doctor B: every day 09:00-13:00 in 15-minute slots.
        // Doctor A2: today's weekday only, 09:00-11:00 in 30-minute slots.
        for (int weekday = 1; weekday <= 7; weekday++) {
            insertSession(CLINIC_A, DOCTOR_A, weekday, "09:00", "13:00", 15);
            insertSession(CLINIC_B, DOCTOR_B, weekday, "09:00", "13:00", 15);
        }
        insertSession(CLINIC_A, DOCTOR_A2, TODAY.getDayOfWeek().getValue(), "09:00", "11:00", 30);

        doctorA = tokenFor(DOCTOR_A_PHONE);
        receptionistA = tokenFor(RECEPTIONIST_A_PHONE);
        doctorA2 = tokenFor(DOCTOR_A2_PHONE);
        doctorB = tokenFor(DOCTOR_B_PHONE);

        asha = registerPatient(doctorA, "Asha Synthetic", "0000000111");
        ravi = registerPatient(doctorA, "Ravi Synthetic", "0000000112");
        meena = registerPatient(doctorA, "Meena Synthetic", "0000000113");
        patientOfB = registerPatient(doctorB, "Beta Synthetic", "0000000211");
    }

    // -- helpers -------------------------------------------------------------

    private void insertSession(UUID clinicId, UUID doctorId, int weekday, String start, String end, int minutes) {
        ownerJdbc.update("""
                insert into doctor_schedules (clinic_id, doctor_id, weekday, start_time, end_time, slot_minutes)
                values (?, ?, ?, ?::time, ?::time, ?)
                """, clinicId, doctorId, weekday, start, end, minutes);
    }

    private String registerPatient(String token, String name, String phone) throws Exception {
        Map<String, Object> body = Map.of("fullName", name, "phone", phone, "gender", "OTHER");
        String response = mockMvc.perform(post("/api/v1/patients")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json(response).get("id").asText();
    }

    private static Map<String, Object> scheduled(String patientId, UUID doctorId, LocalDate date, String time) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("patientId", patientId);
        body.put("doctorId", doctorId.toString());
        body.put("type", "SCHEDULED");
        body.put("appointmentDate", date.toString());
        body.put("slotTime", time);
        return body;
    }

    private static Map<String, Object> walkIn(String patientId, UUID doctorId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("patientId", patientId);
        body.put("doctorId", doctorId.toString());
        body.put("type", "WALK_IN");
        return body;
    }

    private ResultActions book(String token, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post(APPOINTMENTS)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private JsonNode booked(String token, Map<String, Object> body) throws Exception {
        return json(book(token, body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private String bookedId(String token, Map<String, Object> body) throws Exception {
        return booked(token, body).get("id").asText();
    }

    private ResultActions act(String token, String appointmentId, String action) throws Exception {
        return mockMvc.perform(post(APPOINTMENTS + "/" + appointmentId + "/" + action)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private ResultActions cancel(String token, String appointmentId, String reason) throws Exception {
        return mockMvc.perform(post(APPOINTMENTS + "/" + appointmentId + "/cancel")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", reason))));
    }

    private int checkedInToken(String token, String appointmentId) throws Exception {
        String response = act(token, appointmentId, "check-in").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json(response).get("tokenNumber").asInt();
    }

    private String statusInDatabase(String appointmentId) {
        return ownerJdbc.queryForObject(
                "select status from appointments where id = ?::uuid", String.class, appointmentId);
    }

    /** Runs the calls at the same moment on separate threads and returns their HTTP statuses. */
    private List<Integer> runTogether(List<Callable<MvcResult>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        CountDownLatch ready = new CountDownLatch(calls.size());
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<MvcResult> call : calls) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return call.call().getResponse().getStatus();
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(60, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    // -- booking -------------------------------------------------------------

    @Nested
    class Booking {

        @Test
        void booksAScheduledAppointment() throws Exception {
            Map<String, Object> body = scheduled(asha, DOCTOR_A, TOMORROW, "09:15");
            body.put("reason", "  Fever for two days ");

            book(receptionistA, body)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("BOOKED"))
                    .andExpect(jsonPath("$.type").value("SCHEDULED"))
                    .andExpect(jsonPath("$.appointmentDate").value(TOMORROW.toString()))
                    .andExpect(jsonPath("$.slotTime").value("09:15:00"))
                    .andExpect(jsonPath("$.tokenNumber").doesNotExist())
                    .andExpect(jsonPath("$.reason").value("Fever for two days"))
                    .andExpect(jsonPath("$.patient.fullName").value("Asha Synthetic"))
                    .andExpect(jsonPath("$.patient.patientCode").value("P-000001"))
                    .andExpect(jsonPath("$.doctor.fullName").value("Dr. Test Alpha"));

            Map<String, Object> row = ownerJdbc.queryForMap("select clinic_id, booked_by from appointments");
            assertThat(row.get("clinic_id")).isEqualTo(CLINIC_A);
            assertThat(row.get("booked_by")).isEqualTo(RECEPTIONIST_A);
        }

        @Test
        void requiresPatientDoctorTypeDateAndTime() throws Exception {
            book(doctorA, new LinkedHashMap<>())
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("patientId", "doctorId", "type")));

            Map<String, Object> noDate = scheduled(asha, DOCTOR_A, TOMORROW, "09:15");
            noDate.remove("appointmentDate");
            book(doctorA, noDate).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("appointmentDate"));

            Map<String, Object> noTime = scheduled(asha, DOCTOR_A, TOMORROW, "09:15");
            noTime.remove("slotTime");
            book(doctorA, noTime).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("slotTime"));
        }

        @Test
        void rejectsTimesOutsideTheDoctorsHoursOrOffTheSlotGrid() throws Exception {
            // Before opening, at closing, and between two 15-minute slots.
            for (String time : new String[] {"08:45", "13:00", "09:10", "18:00"}) {
                book(doctorA, scheduled(asha, DOCTOR_A, TOMORROW, time))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.errors[0].field").value("slotTime"));
            }
            assertThat(ownerJdbc.queryForObject("select count(*) from appointments", Long.class)).isZero();
        }

        @Test
        void operatingHoursDifferPerDoctor() throws Exception {
            // 09:30 is on doctor A2's 30-minute grid; 09:15 is only on doctor A's.
            book(doctorA, scheduled(asha, DOCTOR_A2, TODAY, "10:30")).andExpect(status().isCreated());
            book(doctorA, scheduled(ravi, DOCTOR_A2, TODAY, "10:15"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("slotTime"));

            // Doctor A2 only works on today's weekday.
            book(doctorA, scheduled(ravi, DOCTOR_A2, TOMORROW, "09:30"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("appointmentDate"));
        }

        @Test
        void rejectsPastDatesPassedSlotsAndDatesTooFarAhead() throws Exception {
            book(doctorA, scheduled(asha, DOCTOR_A, YESTERDAY, "09:15"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("appointmentDate"));

            // It is 10:00: the 09:30 slot has ended, the 09:45 slot ends exactly now.
            for (String time : new String[] {"09:30", "09:45"}) {
                book(doctorA, scheduled(asha, DOCTOR_A, TODAY, time))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.errors[0].field").value("slotTime"));
            }
            book(doctorA, scheduled(asha, DOCTOR_A, TODAY, "10:00")).andExpect(status().isCreated());

            book(doctorA, scheduled(ravi, DOCTOR_A, TODAY.plusDays(91), "09:15"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("appointmentDate"));
        }

        @Test
        void doctorMustBeAnActiveDoctorOfTheClinic() throws Exception {
            // A receptionist is not a doctor.
            book(doctorA, scheduled(asha, RECEPTIONIST_A, TOMORROW, "09:15")).andExpect(status().isNotFound());
            // Another clinic's doctor does not exist as far as clinic A can tell.
            book(doctorA, scheduled(asha, DOCTOR_B, TOMORROW, "09:15")).andExpect(status().isNotFound());

            ownerJdbc.update("update users set active = false where id = ?", DOCTOR_A2);
            book(doctorA, scheduled(asha, DOCTOR_A2, TODAY, "10:30")).andExpect(status().isNotFound());
        }

        @Test
        void slotsEndpointMarksTakenAndPassedTimes() throws Exception {
            booked(doctorA, scheduled(asha, DOCTOR_A, TODAY, "10:15"));

            String response = mockMvc.perform(get("/api/v1/doctors/" + DOCTOR_A + "/slots")
                            .param("date", TODAY.toString())
                            .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.working").value(true))
                    .andExpect(jsonPath("$.slots", hasSize(16)))
                    .andReturn().getResponse().getContentAsString();

            Map<String, Boolean> availability = new LinkedHashMap<>();
            json(response).get("slots").forEach(slot ->
                    availability.put(slot.get("time").asText(), slot.get("available").asBoolean()));
            assertThat(availability)
                    .containsEntry("09:00:00", false)   // passed
                    .containsEntry("09:45:00", false)   // ends exactly now
                    .containsEntry("10:00:00", true)
                    .containsEntry("10:15:00", false)   // taken
                    .containsEntry("12:45:00", true);

            mockMvc.perform(get("/api/v1/doctors/" + DOCTOR_A2 + "/slots")
                            .param("date", TOMORROW.toString())
                            .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.working").value(false))
                    .andExpect(jsonPath("$.slots", hasSize(0)));
        }
    }

    // -- booking conflicts ---------------------------------------------------

    @Nested
    class BookingConflicts {

        @Test
        void aTakenSlotCannotBeBookedAgain() throws Exception {
            booked(doctorA, scheduled(asha, DOCTOR_A, TOMORROW, "09:15"));

            book(receptionistA, scheduled(ravi, DOCTOR_A, TOMORROW, "09:15"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("SLOT_TAKEN"));

            // The neighbouring slot, and the same time with another doctor, are free.
            book(receptionistA, scheduled(ravi, DOCTOR_A, TOMORROW, "09:30")).andExpect(status().isCreated());
            book(receptionistA, scheduled(meena, DOCTOR_A2, TODAY, "10:30")).andExpect(status().isCreated());
        }

        @Test
        void samePatientCannotBeBookedTwiceWithTheSameDoctorOnOneDay() throws Exception {
            booked(doctorA, scheduled(asha, DOCTOR_A, TOMORROW, "09:15"));

            book(receptionistA, scheduled(asha, DOCTOR_A, TOMORROW, "11:00"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DUPLICATE_APPOINTMENT"));

            // Another day, or another doctor, is a different appointment.
            book(receptionistA, scheduled(asha, DOCTOR_A, TOMORROW.plusDays(1), "09:15"))
                    .andExpect(status().isCreated());
            book(receptionistA, scheduled(asha, DOCTOR_A2, TODAY, "10:30")).andExpect(status().isCreated());
        }

        @Test
        void aWalkInIsRefusedWhenThePatientAlreadyHasAnAppointmentToday() throws Exception {
            booked(doctorA, scheduled(asha, DOCTOR_A, TODAY, "10:15"));

            book(receptionistA, walkIn(asha, DOCTOR_A))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DUPLICATE_APPOINTMENT"));
        }

        @Test
        void aCancelledAppointmentFreesItsSlotAndThePatient() throws Exception {
            String first = bookedId(doctorA, scheduled(asha, DOCTOR_A, TOMORROW, "09:15"));
            cancel(doctorA, first, "Patient asked to cancel").andExpect(status().isOk());

            // Someone else can take the slot, and the patient can book again.
            book(receptionistA, scheduled(ravi, DOCTOR_A, TOMORROW, "09:15")).andExpect(status().isCreated());
            book(receptionistA, scheduled(asha, DOCTOR_A, TOMORROW, "09:30")).andExpect(status().isCreated());
        }

        @Test
        void twoReceptionistsBookingTheSameSlotAtOnceGetExactlyOneBooking() throws Exception {
            List<Integer> statuses = runTogether(List.of(
                    () -> book(receptionistA, scheduled(asha, DOCTOR_A, TOMORROW, "09:15")).andReturn(),
                    () -> book(doctorA, scheduled(ravi, DOCTOR_A, TOMORROW, "09:15")).andReturn(),
                    () -> book(doctorA2, scheduled(meena, DOCTOR_A, TOMORROW, "09:15")).andReturn()));

            assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409);
            assertThat(ownerJdbc.queryForObject(
                    "select count(*) from appointments where slot_time = '09:15'", Long.class)).isEqualTo(1);
        }

        @Test
        void aDoubleSubmittedBookingCreatesOneAppointment() throws Exception {
            // The same form sent twice at once, for two different free slots.
            List<Integer> statuses = runTogether(List.of(
                    () -> book(receptionistA, scheduled(asha, DOCTOR_A, TOMORROW, "09:15")).andReturn(),
                    () -> book(receptionistA, scheduled(asha, DOCTOR_A, TOMORROW, "09:30")).andReturn()));

            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
            assertThat(ownerJdbc.queryForObject("select count(*) from appointments", Long.class)).isEqualTo(1);
        }
    }

    // -- queue sequencing ----------------------------------------------------

    @Nested
    class QueueSequencing {

        @Test
        void tokensFollowArrivalOrderNotBookingOrder() throws Exception {
            String early = bookedId(doctorA, scheduled(asha, DOCTOR_A, TODAY, "10:15"));
            String late = bookedId(doctorA, scheduled(ravi, DOCTOR_A, TODAY, "11:30"));

            // The later booking arrives first.
            assertThat(checkedInToken(receptionistA, late)).isEqualTo(1);
            assertThat(booked(receptionistA, walkIn(meena, DOCTOR_A)).get("tokenNumber").asInt()).isEqualTo(2);
            assertThat(checkedInToken(receptionistA, early)).isEqualTo(3);
        }

        @Test
        void checkInRecordsStatusTokenAndTime() throws Exception {
            String id = bookedId(doctorA, scheduled(asha, DOCTOR_A, TODAY, "10:15"));

            act(receptionistA, id, "check-in")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CHECKED_IN"))
                    .andExpect(jsonPath("$.tokenNumber").value(1))
                    .andExpect(jsonPath("$.checkedInAt").exists());
        }

        @Test
        void aWalkInIsCheckedInImmediately() throws Exception {
            book(receptionistA, walkIn(asha, DOCTOR_A))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.type").value("WALK_IN"))
                    .andExpect(jsonPath("$.status").value("CHECKED_IN"))
                    .andExpect(jsonPath("$.appointmentDate").value(TODAY.toString()))
                    .andExpect(jsonPath("$.slotTime").doesNotExist())
                    .andExpect(jsonPath("$.tokenNumber").value(1));
        }

        @Test
        void eachDoctorHasAnIndependentQueue() throws Exception {
            assertThat(booked(receptionistA, walkIn(asha, DOCTOR_A)).get("tokenNumber").asInt()).isEqualTo(1);
            assertThat(booked(receptionistA, walkIn(ravi, DOCTOR_A)).get("tokenNumber").asInt()).isEqualTo(2);
            assertThat(booked(receptionistA, walkIn(asha, DOCTOR_A2)).get("tokenNumber").asInt()).isEqualTo(1);
            assertThat(booked(doctorB, walkIn(patientOfB, DOCTOR_B)).get("tokenNumber").asInt()).isEqualTo(1);
        }

        @Test
        void tokensAreNeverReusedAfterCancellation() throws Exception {
            String first = bookedId(receptionistA, walkIn(asha, DOCTOR_A));       // token 1
            booked(receptionistA, walkIn(ravi, DOCTOR_A));                         // token 2
            cancel(receptionistA, first, "Left").andExpect(status().isOk());

            assertThat(booked(receptionistA, walkIn(meena, DOCTOR_A)).get("tokenNumber").asInt()).isEqualTo(3);
            // The same patient coming back gets a new token, not the old one.
            assertThat(booked(receptionistA, walkIn(asha, DOCTOR_A)).get("tokenNumber").asInt()).isEqualTo(4);
        }

        @Test
        void onlyTodaysAppointmentsCanBeCheckedIn() throws Exception {
            String tomorrow = bookedId(doctorA, scheduled(asha, DOCTOR_A, TOMORROW, "09:15"));

            act(receptionistA, tomorrow, "check-in")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("NOT_TODAY"));
            assertThat(statusInDatabase(tomorrow)).isEqualTo("BOOKED");
        }

        @Test
        void aPatientCannotBeCheckedInTwice() throws Exception {
            String id = bookedId(doctorA, scheduled(asha, DOCTOR_A, TODAY, "10:15"));
            checkedInToken(receptionistA, id);

            act(receptionistA, id, "check-in")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_STATUS"));
            assertThat(ownerJdbc.queryForObject(
                    "select token_number from appointments where id = ?::uuid", Integer.class, id)).isEqualTo(1);
        }
    }

    // -- concurrent check-ins ------------------------------------------------

    @Nested
    class ConcurrentCheckIns {

        private static final int PATIENTS = 12;

        @Test
        void simultaneousCheckInsGetDistinctConsecutiveTokens() throws Exception {
            // Twelve patients with bookings for today, all arriving at once.
            List<String> appointmentIds = new ArrayList<>();
            for (int i = 0; i < PATIENTS; i++) {
                String patient = registerPatient(doctorA, "Crowd Synthetic " + i, String.format("00000003%02d", i));
                String time = String.format("%02d:%02d", 10 + (i / 4), (i % 4) * 15);
                appointmentIds.add(bookedId(doctorA, scheduled(patient, DOCTOR_A, TODAY, time)));
            }

            List<Callable<MvcResult>> calls = appointmentIds.stream()
                    .<Callable<MvcResult>>map(id -> () -> act(receptionistA, id, "check-in").andReturn())
                    .toList();
            List<Integer> statuses = runTogether(calls);

            assertThat(statuses).containsOnly(200);
            List<Integer> tokens = ownerJdbc.queryForList(
                    "select token_number from appointments where doctor_id = ? order by token_number",
                    Integer.class, DOCTOR_A);
            assertThat(tokens).containsExactlyElementsOf(IntStream.rangeClosed(1, PATIENTS).boxed().toList());
        }

        @Test
        void simultaneousWalkInsAndCheckInsShareOneSequence() throws Exception {
            List<Callable<MvcResult>> calls = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                String booked = registerPatient(doctorA, "Booked Synthetic " + i, String.format("00000004%02d", i));
                String id = bookedId(doctorA, scheduled(booked, DOCTOR_A, TODAY, String.format("11:%02d", i * 15)));
                calls.add(() -> act(receptionistA, id, "check-in").andReturn());

                String walker = registerPatient(doctorA, "Walker Synthetic " + i, String.format("00000005%02d", i));
                calls.add(() -> book(doctorA, walkIn(walker, DOCTOR_A)).andReturn());
            }

            List<Integer> statuses = runTogether(calls);

            assertThat(statuses).containsExactlyInAnyOrder(200, 200, 200, 200, 201, 201, 201, 201);
            assertThat(ownerJdbc.queryForList(
                    "select token_number from appointments where doctor_id = ? order by token_number",
                    Integer.class, DOCTOR_A)).containsExactly(1, 2, 3, 4, 5, 6, 7, 8);
        }

        @Test
        void checkingInTheSameAppointmentFromTwoScreensGivesOneToken() throws Exception {
            String id = bookedId(doctorA, scheduled(asha, DOCTOR_A, TODAY, "10:15"));

            List<Integer> statuses = runTogether(List.of(
                    () -> act(receptionistA, id, "check-in").andReturn(),
                    () -> act(doctorA, id, "check-in").andReturn(),
                    () -> act(doctorA2, id, "check-in").andReturn()));

            assertThat(statuses).containsExactlyInAnyOrder(200, 409, 409);
            assertThat(ownerJdbc.queryForObject(
                    "select token_number from appointments where id = ?::uuid", Integer.class, id)).isEqualTo(1);
            assertThat(ownerJdbc.queryForObject(
                    "select count(*) from audit_logs where action = 'APPOINTMENT_CHECKED_IN'", Long.class))
                    .isEqualTo(1);
        }
    }

    // -- cancellation and other status changes -------------------------------

    @Nested
    class CancellationAndStatus {

        @Test
        void cancelsABookedAppointmentWithAReason() throws Exception {
            String id = bookedId(doctorA, scheduled(asha, DOCTOR_A, TOMORROW, "09:15"));

            cancel(receptionistA, id, "  Patient is travelling ")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.cancelReason").value("Patient is travelling"))
                    .andExpect(jsonPath("$.cancelledAt").exists());

            Map<String, Object> audit = ownerJdbc.queryForMap(
                    "select user_id, old_value ->> 'status' as was, new_value ->> 'status' as now "
                            + "from audit_logs where action = 'APPOINTMENT_CANCELLED'");
            assertThat(audit.get("user_id")).isEqualTo(RECEPTIONIST_A);
            assertThat(audit.get("was")).isEqualTo("BOOKED");
            assertThat(audit.get("now")).isEqualTo("CANCELLED");
        }

        @Test
        void cancellingWithoutABodyIsAllowed() throws Exception {
            String id = bookedId(doctorA, scheduled(asha, DOCTOR_A, TOMORROW, "09:15"));

            act(receptionistA, id, "cancel")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.cancelReason").doesNotExist());
        }

        @Test
        void aWaitingPatientCanBeCancelledButAConsultationInProgressCannot() throws Exception {
            String waiting = bookedId(receptionistA, walkIn(asha, DOCTOR_A));
            cancel(receptionistA, waiting, "Left before being seen").andExpect(status().isOk());

            String inProgress = bookedId(receptionistA, walkIn(ravi, DOCTOR_A));
            act(doctorA, inProgress, "start").andExpect(status().isOk());
            cancel(receptionistA, inProgress, "Too late")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_STATUS"));
            assertThat(statusInDatabase(inProgress)).isEqualTo("IN_CONSULTATION");
        }

        @Test
        void aCancelledAppointmentCannotBeChangedAgain() throws Exception {
            String id = bookedId(doctorA, scheduled(asha, DOCTOR_A, TODAY, "10:15"));
            cancel(receptionistA, id, "Cancelled").andExpect(status().isOk());

            for (String action : new String[] {"check-in", "start", "complete", "no-show", "cancel"}) {
                act(receptionistA, id, action)
                        .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.code").value("INVALID_STATUS"));
            }
            assertThat(statusInDatabase(id)).isEqualTo("CANCELLED");
        }

        @Test
        void fullVisitFromBookingToCompletion() throws Exception {
            String id = bookedId(doctorA, scheduled(asha, DOCTOR_A, TODAY, "10:15"));

            // Cannot start or complete before the patient has arrived.
            act(doctorA, id, "start").andExpect(status().isConflict());
            act(doctorA, id, "complete").andExpect(status().isConflict());

            act(receptionistA, id, "check-in").andExpect(jsonPath("$.status").value("CHECKED_IN"));
            act(doctorA, id, "start")
                    .andExpect(jsonPath("$.status").value("IN_CONSULTATION"))
                    .andExpect(jsonPath("$.startedAt").exists());
            act(doctorA, id, "complete")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.completedAt").exists())
                    .andExpect(jsonPath("$.tokenNumber").value(1));

            act(doctorA, id, "complete").andExpect(status().isConflict());
        }

        @Test
        void aWaitingPatientCanBeCompletedWithoutMarkingTheStart() throws Exception {
            String id = bookedId(receptionistA, walkIn(asha, DOCTOR_A));

            act(receptionistA, id, "complete")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.startedAt").exists());
        }

        @Test
        void noShowAppliesToTodayOrEarlierAndFreesTheSlot() throws Exception {
            String future = bookedId(doctorA, scheduled(asha, DOCTOR_A, TOMORROW, "09:15"));
            act(receptionistA, future, "no-show")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("NOT_TODAY"));

            String today = bookedId(doctorA, scheduled(ravi, DOCTOR_A, TODAY, "10:15"));
            act(receptionistA, today, "no-show")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("NO_SHOW"));

            book(receptionistA, scheduled(meena, DOCTOR_A, TODAY, "10:15")).andExpect(status().isCreated());
        }

        @Test
        void unknownAppointmentIsNotFound() throws Exception {
            act(receptionistA, UUID.randomUUID().toString(), "check-in").andExpect(status().isNotFound());
        }
    }

    // -- today's list and filters --------------------------------------------

    @Nested
    class ListAndFilters {

        private String ashaToday;
        private String raviToday;

        @BeforeEach
        void bookAcrossDoctorsAndDays() throws Exception {
            ashaToday = bookedId(doctorA, scheduled(asha, DOCTOR_A, TODAY, "11:00"));
            raviToday = bookedId(doctorA, scheduled(ravi, DOCTOR_A, TODAY, "10:15"));
            booked(doctorA, scheduled(meena, DOCTOR_A2, TODAY, "10:30"));
            booked(doctorA, scheduled(meena, DOCTOR_A, TOMORROW, "09:00"));
        }

        private ResultActions list(String token, String... params) throws Exception {
            var request = get(APPOINTMENTS).header(HttpHeaders.AUTHORIZATION, bearer(token));
            for (int i = 0; i < params.length; i += 2) {
                request.param(params[i], params[i + 1]);
            }
            return mockMvc.perform(request);
        }

        @Test
        void showsTodaysAppointmentsByDefaultInTimeOrder() throws Exception {
            list(receptionistA)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[*].patient.fullName",
                            contains("Ravi Synthetic", "Meena Synthetic", "Asha Synthetic")))
                    .andExpect(jsonPath("$[*].slotTime", contains("10:15:00", "10:30:00", "11:00:00")));
        }

        @Test
        void filtersByDoctor() throws Exception {
            list(receptionistA, "doctorId", DOCTOR_A2.toString())
                    .andExpect(jsonPath("$[*].patient.fullName", contains("Meena Synthetic")));
            list(receptionistA, "doctorId", DOCTOR_A.toString())
                    .andExpect(jsonPath("$[*].patient.fullName", contains("Ravi Synthetic", "Asha Synthetic")));
        }

        @Test
        void filtersByStatus() throws Exception {
            checkedInToken(receptionistA, ashaToday);
            cancel(receptionistA, raviToday, "Cancelled").andExpect(status().isOk());

            list(receptionistA, "status", "CHECKED_IN")
                    .andExpect(jsonPath("$[*].patient.fullName", contains("Asha Synthetic")));
            list(receptionistA, "status", "CANCELLED")
                    .andExpect(jsonPath("$[*].patient.fullName", contains("Ravi Synthetic")));
            list(receptionistA, "status", "BOOKED,CHECKED_IN")
                    .andExpect(jsonPath("$[*].patient.fullName", contains("Meena Synthetic", "Asha Synthetic")));
            list(receptionistA, "status", "COMPLETED").andExpect(jsonPath("$", hasSize(0)));
        }

        @Test
        void combinesDoctorAndStatusFilters() throws Exception {
            checkedInToken(receptionistA, ashaToday);

            list(receptionistA, "doctorId", DOCTOR_A.toString(), "status", "BOOKED")
                    .andExpect(jsonPath("$[*].patient.fullName", contains("Ravi Synthetic")));
        }

        @Test
        void listsAnotherDayOrARangeForTheCalendar() throws Exception {
            list(receptionistA, "date", TOMORROW.toString())
                    .andExpect(jsonPath("$[*].patient.fullName", contains("Meena Synthetic")));

            list(receptionistA, "from", TODAY.toString(), "to", TOMORROW.toString())
                    .andExpect(jsonPath("$", hasSize(4)))
                    .andExpect(jsonPath("$[3].appointmentDate").value(TOMORROW.toString()));
        }

        @Test
        void rejectsABackwardsOrOverlongRangeAndUnknownStatus() throws Exception {
            list(receptionistA, "from", TOMORROW.toString(), "to", TODAY.toString())
                    .andExpect(status().isBadRequest());
            list(receptionistA, "from", TODAY.toString(), "to", TODAY.plusDays(40).toString())
                    .andExpect(status().isBadRequest());
            list(receptionistA, "status", "ASLEEP").andExpect(status().isBadRequest());
        }
    }

    // -- working hours -------------------------------------------------------

    @Nested
    class WorkingHours {

        private ResultActions replaceSchedule(String token, UUID doctorId, List<Map<String, Object>> sessions)
                throws Exception {
            return mockMvc.perform(put("/api/v1/doctors/" + doctorId + "/schedule")
                    .header(HttpHeaders.AUTHORIZATION, bearer(token))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("sessions", sessions))));
        }

        private static Map<String, Object> session(int weekday, String start, String end, int minutes) {
            return Map.of("weekday", weekday, "startTime", start, "endTime", end, "slotMinutes", minutes);
        }

        @Test
        void ownerReplacesADoctorsHoursAndBookingFollowsThem() throws Exception {
            int tomorrowWeekday = TOMORROW.getDayOfWeek().getValue();

            replaceSchedule(doctorA, DOCTOR_A2, List.of(
                    session(tomorrowWeekday, "17:00", "19:00", 20),
                    session(tomorrowWeekday, "09:00", "10:00", 20)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(2)))
                    .andExpect(jsonPath("$[0].startTime").value("09:00:00"))
                    .andExpect(jsonPath("$[1].startTime").value("17:00:00"));

            book(receptionistA, scheduled(asha, DOCTOR_A2, TOMORROW, "17:20")).andExpect(status().isCreated());
            // The old hours (today's weekday, 30-minute slots) are gone.
            book(receptionistA, scheduled(ravi, DOCTOR_A2, TODAY, "10:30")).andExpect(status().isBadRequest());
        }

        @Test
        void aDoctorCanChangeTheirOwnHoursButNotAColleagues() throws Exception {
            replaceSchedule(doctorA2, DOCTOR_A2, List.of(session(1, "10:00", "12:00", 15)))
                    .andExpect(status().isOk());
            replaceSchedule(doctorA2, DOCTOR_A, List.of(session(1, "10:00", "12:00", 15)))
                    .andExpect(status().isForbidden());
        }

        @Test
        void aReceptionistCannotChangeHoursButCanReadThem() throws Exception {
            replaceSchedule(receptionistA, DOCTOR_A, List.of(session(1, "10:00", "12:00", 15)))
                    .andExpect(status().isForbidden());

            mockMvc.perform(get("/api/v1/doctors/" + DOCTOR_A + "/schedule")
                            .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(7)));
        }

        @Test
        void rejectsOverlappingBackwardsOrTooShortSessions() throws Exception {
            replaceSchedule(doctorA, DOCTOR_A, List.of(
                    session(1, "09:00", "12:00", 15), session(1, "11:00", "13:00", 15)))
                    .andExpect(status().isBadRequest());
            replaceSchedule(doctorA, DOCTOR_A, List.of(session(1, "12:00", "09:00", 15)))
                    .andExpect(status().isBadRequest());
            replaceSchedule(doctorA, DOCTOR_A, List.of(session(1, "09:00", "09:10", 15)))
                    .andExpect(status().isBadRequest());
            replaceSchedule(doctorA, DOCTOR_A, List.of(session(8, "09:00", "12:00", 15)))
                    .andExpect(status().isBadRequest());
            replaceSchedule(doctorA, DOCTOR_A, List.of(session(1, "09:00", "12:00", 3)))
                    .andExpect(status().isBadRequest());

            // Nothing was changed by the rejected requests.
            assertThat(ownerJdbc.queryForObject(
                    "select count(*) from doctor_schedules where doctor_id = ?", Long.class, DOCTOR_A)).isEqualTo(7);
        }

        @Test
        void listsOnlyTheClinicsActiveDoctors() throws Exception {
            mockMvc.perform(get("/api/v1/doctors").header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[*].fullName", contains("Dr. Test Alpha", "Dr. Test Alpha Two")));
        }
    }

    // -- access --------------------------------------------------------------

    @Nested
    class ClinicAccess {

        private String appointmentOfA;

        @BeforeEach
        void bookInClinicA() throws Exception {
            appointmentOfA = bookedId(doctorA, scheduled(asha, DOCTOR_A, TODAY, "10:15"));
        }

        @Test
        void everyEndpointRequiresAToken() throws Exception {
            mockMvc.perform(get(APPOINTMENTS)).andExpect(status().isUnauthorized());
            mockMvc.perform(get(APPOINTMENTS + "/" + appointmentOfA)).andExpect(status().isUnauthorized());
            mockMvc.perform(post(APPOINTMENTS).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
            mockMvc.perform(post(APPOINTMENTS + "/" + appointmentOfA + "/check-in"))
                    .andExpect(status().isUnauthorized());
            mockMvc.perform(get("/api/v1/doctors")).andExpect(status().isUnauthorized());
            mockMvc.perform(get("/api/v1/doctors/" + DOCTOR_A + "/slots").param("date", TODAY.toString()))
                    .andExpect(status().isUnauthorized());

            assertThat(statusInDatabase(appointmentOfA)).isEqualTo("BOOKED");
        }

        @Test
        void anotherClinicCannotSeeAnAppointment() throws Exception {
            mockMvc.perform(get(APPOINTMENTS + "/" + appointmentOfA)
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get(APPOINTMENTS).header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                    .andExpect(jsonPath("$", hasSize(0)));
            mockMvc.perform(get(APPOINTMENTS).param("doctorId", DOCTOR_A.toString())
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                    .andExpect(jsonPath("$", hasSize(0)));
        }

        @Test
        void anotherClinicCannotChangeAnAppointment() throws Exception {
            for (String action : new String[] {"check-in", "start", "complete", "cancel", "no-show"}) {
                act(doctorB, appointmentOfA, action).andExpect(status().isNotFound());
            }
            assertThat(statusInDatabase(appointmentOfA)).isEqualTo("BOOKED");
        }

        @Test
        void aClinicCannotBookAnotherClinicsPatientOrDoctor() throws Exception {
            book(doctorB, scheduled(asha, DOCTOR_B, TOMORROW, "09:15")).andExpect(status().isNotFound());
            book(doctorB, scheduled(patientOfB, DOCTOR_A, TOMORROW, "09:15")).andExpect(status().isNotFound());
            book(doctorB, walkIn(asha, DOCTOR_B)).andExpect(status().isNotFound());

            assertThat(ownerJdbc.queryForObject(
                    "select count(*) from appointments where clinic_id = ?", Long.class, CLINIC_B)).isZero();
        }

        @Test
        void anotherClinicCannotReadOrChangeADoctorsHours() throws Exception {
            mockMvc.perform(get("/api/v1/doctors/" + DOCTOR_A + "/schedule")
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/api/v1/doctors/" + DOCTOR_A + "/slots").param("date", TODAY.toString())
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorB)))
                    .andExpect(status().isNotFound());
            mockMvc.perform(put("/api/v1/doctors/" + DOCTOR_A + "/schedule")
                            .header(HttpHeaders.AUTHORIZATION, bearer(doctorB))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"sessions\":[]}"))
                    .andExpect(status().isNotFound());
        }

        @Test
        void theSameSlotCanBeBookedInTwoClinics() throws Exception {
            book(doctorB, scheduled(patientOfB, DOCTOR_B, TODAY, "10:15")).andExpect(status().isCreated());
        }
    }
}
