package com.clinicpilot.report;

import static com.clinicpilot.support.TestClockConfig.NOW;
import static com.clinicpilot.support.TestClockConfig.TODAY;
import static com.clinicpilot.support.TestClockConfig.TOMORROW;
import static com.clinicpilot.support.TestClockConfig.YESTERDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.clinicpilot.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Billing and the reports built on it, end to end against the real PostgreSQL
 * schema. The clock is frozen at 10:00 on {@code TODAY}, so every payment
 * taken through the API is "today". All data is synthetic.
 */
class BillingAndReportsIntegrationTest extends IntegrationTestBase {

    private static final String SUMMARY = "/api/v1/reports/summary";
    private static final String CSV = "/api/v1/reports/daily.csv";

    private String ownerA;        // clinic owner: sees revenue
    private String receptionistA; // does not
    private String doctorA2;      // a doctor, but not the owner: does not
    private String ownerB;

    private String asha;
    private String ravi;
    private String meena;

    @BeforeEach
    void arrange() throws Exception {
        for (int weekday = 1; weekday <= 7; weekday++) {
            insertSession(CLINIC_A, DOCTOR_A, weekday);
            insertSession(CLINIC_A, DOCTOR_A2, weekday);
            insertSession(CLINIC_B, DOCTOR_B, weekday);
        }
        ownerA = tokenFor(DOCTOR_A_PHONE);
        receptionistA = tokenFor(RECEPTIONIST_A_PHONE);
        doctorA2 = tokenFor(DOCTOR_A2_PHONE);
        ownerB = tokenFor(DOCTOR_B_PHONE);
        asha = registerPatient(receptionistA, "Asha Synthetic", "0000000111");
        ravi = registerPatient(receptionistA, "Ravi Synthetic", "0000000112");
        meena = registerPatient(receptionistA, "Meena Synthetic", "0000000113");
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
                        .content(objectMapper.writeValueAsString(
                                Map.of("fullName", name, "phone", phone, "gender", "OTHER"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private String book(String token, String patientId, UUID doctorId, LocalDate date, String time) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("patientId", patientId);
        body.put("doctorId", doctorId.toString());
        body.put("type", "SCHEDULED");
        body.put("appointmentDate", date.toString());
        body.put("slotTime", time);
        return json(mockMvc.perform(post("/api/v1/appointments")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private void act(String appointmentId, String action) throws Exception {
        mockMvc.perform(post("/api/v1/appointments/" + appointmentId + "/" + action)
                        .header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                .andExpect(status().isOk());
    }

    /** A visit today that has been seen and completed. */
    private String completedVisit(String patientId, UUID doctorId, String time) throws Exception {
        String id = book(receptionistA, patientId, doctorId, TODAY, time);
        act(id, "check-in");
        act(id, "complete");
        return id;
    }

    private ResultActions bill(String token, String appointmentId, String amount) throws Exception {
        return mockMvc.perform(put("/api/v1/appointments/" + appointmentId + "/bill")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":" + amount + "}"));
    }

    private ResultActions pay(String token, String appointmentId, String amount, String mode) throws Exception {
        return mockMvc.perform(post("/api/v1/appointments/" + appointmentId + "/payments")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":" + amount + ",\"mode\":\"" + mode + "\"}"));
    }

    private ResultActions voidPayment(String token, String paymentId, String reason) throws Exception {
        return mockMvc.perform(post("/api/v1/payments/" + paymentId + "/void")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", reason))));
    }

    /** Bills the visit and takes one payment; returns the payment id. */
    private String billAndPay(String appointmentId, String billed, String paid, String mode) throws Exception {
        bill(receptionistA, appointmentId, billed).andExpect(status().isOk());
        JsonNode billing = json(pay(receptionistA, appointmentId, paid, mode).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        return billing.get("payments").get(billing.get("payments").size() - 1).get("id").asText();
    }

    private ResultActions summary(String token, String... params) throws Exception {
        var request = get(SUMMARY).header(HttpHeaders.AUTHORIZATION, bearer(token));
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(request);
    }

    // -- billing -------------------------------------------------------------

    @Nested
    class Billing {

        @Test
        void billsAVisitAndTakesPaymentsUntilItIsSettled() throws Exception {
            String visit = completedVisit(asha, DOCTOR_A, "10:15");

            bill(receptionistA, visit, "500")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.billedAmount").value(500.00))
                    .andExpect(jsonPath("$.paidAmount").value(0))
                    .andExpect(jsonPath("$.pendingAmount").value(500.00));

            pay(receptionistA, visit, "200", "CASH")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paidAmount").value(200.00))
                    .andExpect(jsonPath("$.pendingAmount").value(300.00));
            pay(receptionistA, visit, "300", "UPI")
                    .andExpect(jsonPath("$.paidAmount").value(500.00))
                    .andExpect(jsonPath("$.pendingAmount").value(0.00))
                    .andExpect(jsonPath("$.payments", hasSize(2)));

            Map<String, Object> row = ownerJdbc.queryForMap(
                    "select clinic_id, received_by, mode from payments where amount = 300");
            assertThat(row.get("clinic_id")).isEqualTo(CLINIC_A);
            assertThat(row.get("received_by")).isEqualTo(RECEPTIONIST_A);
            assertThat(row.get("mode")).isEqualTo("UPI");
            assertThat(ownerJdbc.queryForObject(
                    "select count(*) from audit_logs where action = 'PAYMENT_RECORDED'", Long.class)).isEqualTo(2);
        }

        @Test
        void refusesAPaymentWithoutABillOrBeyondWhatIsOwed() throws Exception {
            String visit = completedVisit(asha, DOCTOR_A, "10:15");

            pay(receptionistA, visit, "100", "CASH")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("NOT_BILLED"));

            bill(receptionistA, visit, "500").andExpect(status().isOk());
            pay(receptionistA, visit, "500.01", "CASH")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("OVERPAYMENT"));
            pay(receptionistA, visit, "400", "CASH").andExpect(status().isOk());
            pay(receptionistA, visit, "100.01", "CASH").andExpect(status().isConflict());

            assertThat(ownerJdbc.queryForObject("select count(*) from payments", Long.class)).isEqualTo(1);
        }

        @Test
        void rejectsInvalidAmountsAndModes() throws Exception {
            String visit = completedVisit(asha, DOCTOR_A, "10:15");

            bill(receptionistA, visit, "-1").andExpect(status().isBadRequest());
            bill(receptionistA, visit, "10.005").andExpect(status().isBadRequest());
            bill(receptionistA, visit, "500").andExpect(status().isOk());
            for (String amount : new String[] {"0", "-50", "1.999"}) {
                pay(receptionistA, visit, amount, "CASH")
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.errors[0].field").value("amount"));
            }
            pay(receptionistA, visit, "100", "CHEQUE").andExpect(status().isBadRequest());
        }

        @Test
        void aVoidedPaymentStopsCountingAndCanBeReplaced() throws Exception {
            String visit = completedVisit(asha, DOCTOR_A, "10:15");
            String wrong = billAndPay(visit, "500", "500", "CASH");

            voidPayment(ownerA, wrong, "  Wrong amount entered ")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paidAmount").value(0))
                    .andExpect(jsonPath("$.pendingAmount").value(500.00))
                    .andExpect(jsonPath("$.payments[0].voided").value(true))
                    .andExpect(jsonPath("$.payments[0].voidReason").value("Wrong amount entered"));

            pay(receptionistA, visit, "300", "CASH").andExpect(status().isOk())
                    .andExpect(jsonPath("$.paidAmount").value(300.00));

            // The voided record is kept, and cannot be voided twice.
            assertThat(ownerJdbc.queryForObject("select count(*) from payments", Long.class)).isEqualTo(2);
            voidPayment(ownerA, wrong, "Again")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ALREADY_VOIDED"));
        }

        @Test
        void voidingNeedsAReason() throws Exception {
            String visit = completedVisit(asha, DOCTOR_A, "10:15");
            String payment = billAndPay(visit, "500", "500", "CASH");

            voidPayment(ownerA, payment, "   ").andExpect(status().isBadRequest());
            assertThat(ownerJdbc.queryForObject(
                    "select count(*) from payments where voided_at is null", Long.class)).isEqualTo(1);
        }

        @Test
        void theBillCannotDropBelowWhatHasBeenReceived() throws Exception {
            String visit = completedVisit(asha, DOCTOR_A, "10:15");
            billAndPay(visit, "500", "300", "CASH");

            bill(receptionistA, visit, "299.99")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("BELOW_PAID"));
            bill(receptionistA, visit, "300").andExpect(status().isOk())
                    .andExpect(jsonPath("$.pendingAmount").value(0.00));
        }

        @Test
        void aCancelledAppointmentCannotBeBilled() throws Exception {
            String visit = book(receptionistA, asha, DOCTOR_A, TODAY, "10:15");
            act(visit, "cancel");

            bill(receptionistA, visit, "500")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("VISIT_NOT_BILLABLE"));
        }

        @Test
        void twoPeopleTakingTheSamePaymentAtOnceCannotOverpayTheVisit() throws Exception {
            String visit = completedVisit(asha, DOCTOR_A, "10:15");
            bill(receptionistA, visit, "500").andExpect(status().isOk());

            ExecutorService pool = Executors.newFixedThreadPool(3);
            CountDownLatch go = new CountDownLatch(1);
            try {
                List<Future<Integer>> attempts = new ArrayList<>();
                for (String token : new String[] {receptionistA, ownerA, doctorA2}) {
                    attempts.add(pool.submit(() -> {
                        go.await();
                        return pay(token, visit, "500", "CASH").andReturn().getResponse().getStatus();
                    }));
                }
                go.countDown();
                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> attempt : attempts) {
                    statuses.add(attempt.get());
                }
                assertThat(statuses).containsExactlyInAnyOrder(200, 409, 409);
            } finally {
                pool.shutdownNow();
            }
            assertThat(ownerJdbc.queryForObject("select sum(amount) from payments", java.math.BigDecimal.class))
                    .isEqualByComparingTo("500");
        }

        @Test
        void anotherClinicCannotSeeBillOrVoidAnything() throws Exception {
            String visit = completedVisit(asha, DOCTOR_A, "10:15");
            String payment = billAndPay(visit, "500", "200", "CASH");

            mockMvc.perform(get("/api/v1/appointments/" + visit + "/billing")
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerB)))
                    .andExpect(status().isNotFound());
            bill(ownerB, visit, "1").andExpect(status().isNotFound());
            pay(ownerB, visit, "100", "CASH").andExpect(status().isNotFound());
            voidPayment(ownerB, payment, "Not ours").andExpect(status().isNotFound());
            mockMvc.perform(get("/api/v1/appointments/" + visit + "/billing")).andExpect(status().isUnauthorized());

            assertThat(ownerJdbc.queryForObject(
                    "select count(*) from payments where voided_at is null", Long.class)).isEqualTo(1);
        }
    }

    // -- reports -------------------------------------------------------------

    @Nested
    class Reports {

        /**
         * Today at clinic A:
         *   Asha  (Dr A)   completed, billed 500, paid 500 by UPI
         *   Ravi  (Dr A)   completed, billed 800, paid 300 in cash
         *   Meena (Dr A2)  completed, billed 400, nothing paid
         *   Meena (Dr A)   cancelled
         */
        @BeforeEach
        void aDayAtTheClinic() throws Exception {
            billAndPay(completedVisit(asha, DOCTOR_A, "10:15"), "500", "500", "UPI");
            billAndPay(completedVisit(ravi, DOCTOR_A, "10:30"), "800", "300", "CASH");
            bill(receptionistA, completedVisit(meena, DOCTOR_A2, "10:45"), "400").andExpect(status().isOk());
            String cancelled = book(receptionistA, meena, DOCTOR_A, TODAY, "11:00");
            act(cancelled, "cancel");
        }

        @Test
        void todayIsTheDefaultAndTheOwnerSeesEveryFigure() throws Exception {
            summary(ownerA)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.from").value(TODAY.toString()))
                    .andExpect(jsonPath("$.to").value(TODAY.toString()))
                    .andExpect(jsonPath("$.appointments.total").value(4))
                    .andExpect(jsonPath("$.appointments.completed").value(3))
                    .andExpect(jsonPath("$.appointments.cancelled").value(1))
                    .andExpect(jsonPath("$.appointments.noShow").value(0))
                    .andExpect(jsonPath("$.newPatients").value(3))
                    .andExpect(jsonPath("$.revenueVisible").value(true))
                    .andExpect(jsonPath("$.revenue.billed").value(1700.00))
                    .andExpect(jsonPath("$.revenue.collected").value(800.00))
                    .andExpect(jsonPath("$.revenue.pending").value(900.00))
                    .andExpect(jsonPath("$.revenue.collectedByMode.UPI").value(500.00))
                    .andExpect(jsonPath("$.revenue.collectedByMode.CASH").value(300.00))
                    .andExpect(jsonPath("$.revenue.collectedByMode.CARD").value(0.00))
                    .andExpect(jsonPath("$.daily", hasSize(1)))
                    .andExpect(jsonPath("$.daily[0].billed").value(1700.00))
                    .andExpect(jsonPath("$.daily[0].collected").value(800.00))
                    .andExpect(jsonPath("$.monthly", hasSize(12)))
                    .andExpect(jsonPath("$.monthly[11].month").value(TODAY.toString().substring(0, 7)))
                    .andExpect(jsonPath("$.monthly[11].collected").value(800.00))
                    .andExpect(jsonPath("$.monthly[10].collected").value(0.00));
        }

        @Test
        void collectedComesFromPaymentRecordsNotFromBills() throws Exception {
            // Raising a bill changes billed and pending, and leaves collected alone.
            String visit = ownerJdbc.queryForObject(
                    "select id::text from appointments where patient_id = ?::uuid and status = 'COMPLETED'",
                    String.class, meena);
            bill(receptionistA, visit, "5000").andExpect(status().isOk());

            summary(ownerA)
                    .andExpect(jsonPath("$.revenue.billed").value(6300.00))
                    .andExpect(jsonPath("$.revenue.collected").value(800.00))
                    .andExpect(jsonPath("$.revenue.pending").value(5500.00));
        }

        @Test
        void aVoidedPaymentLeavesTheReport() throws Exception {
            String payment = ownerJdbc.queryForObject(
                    "select id::text from payments where mode = 'UPI'", String.class);
            voidPayment(ownerA, payment, "Paid twice by mistake").andExpect(status().isOk());

            summary(ownerA)
                    .andExpect(jsonPath("$.revenue.collected").value(300.00))
                    .andExpect(jsonPath("$.revenue.pending").value(1400.00))
                    .andExpect(jsonPath("$.revenue.collectedByMode.UPI").value(0.00));
        }

        @Test
        void filtersByDoctor() throws Exception {
            summary(ownerA, "doctorId", DOCTOR_A2.toString())
                    .andExpect(jsonPath("$.appointments.total").value(1))
                    .andExpect(jsonPath("$.appointments.completed").value(1))
                    .andExpect(jsonPath("$.appointments.cancelled").value(0))
                    .andExpect(jsonPath("$.revenue.billed").value(400.00))
                    .andExpect(jsonPath("$.revenue.collected").value(0.00))
                    .andExpect(jsonPath("$.revenue.pending").value(400.00));

            summary(ownerA, "doctorId", DOCTOR_A.toString())
                    .andExpect(jsonPath("$.appointments.total").value(3))
                    .andExpect(jsonPath("$.revenue.billed").value(1300.00))
                    .andExpect(jsonPath("$.revenue.collected").value(800.00));
        }

        @Test
        void filtersByDateRangeAndPutsCollectionOnThePaymentDay() throws Exception {
            // Ravi's balance is settled tomorrow; move that payment's time by hand.
            String raviVisit = ownerJdbc.queryForObject(
                    "select id::text from appointments where patient_id = ?::uuid", String.class, ravi);
            pay(receptionistA, raviVisit, "500", "CARD").andExpect(status().isOk());
            ownerJdbc.update("update payments set paid_at = ? where mode = 'CARD'",
                    Timestamp.from(NOW.toInstant().plus(Duration.ofDays(1))));

            summary(ownerA)   // today only
                    .andExpect(jsonPath("$.revenue.collected").value(800.00))
                    .andExpect(jsonPath("$.revenue.pending").value(400.00));   // only Meena still owes

            summary(ownerA, "from", TOMORROW.toString(), "to", TOMORROW.toString())
                    .andExpect(jsonPath("$.appointments.total").value(0))
                    .andExpect(jsonPath("$.revenue.billed").value(0.00))
                    .andExpect(jsonPath("$.revenue.collected").value(500.00));

            summary(ownerA, "from", YESTERDAY.toString(), "to", TOMORROW.toString())
                    .andExpect(jsonPath("$.daily", hasSize(3)))
                    .andExpect(jsonPath("$.daily[0].appointments").value(0))
                    .andExpect(jsonPath("$.daily[1].collected").value(800.00))
                    .andExpect(jsonPath("$.daily[2].collected").value(500.00))
                    .andExpect(jsonPath("$.revenue.collected").value(1300.00));
        }

        @Test
        void aRangeWithNothingInItIsAllZeros() throws Exception {
            LocalDate later = TODAY.plusDays(30);

            summary(ownerA, "from", later.toString(), "to", later.plusDays(2).toString())
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.appointments.total").value(0))
                    .andExpect(jsonPath("$.newPatients").value(0))
                    .andExpect(jsonPath("$.revenue.billed").value(0.00))
                    .andExpect(jsonPath("$.revenue.collected").value(0.00))
                    .andExpect(jsonPath("$.daily", hasSize(3)));
        }

        @Test
        void staffOtherThanTheOwnerSeeCountsButNoMoney() throws Exception {
            for (String token : new String[] {receptionistA, doctorA2}) {
                summary(token)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.appointments.total").value(4))
                        .andExpect(jsonPath("$.newPatients").value(3))
                        .andExpect(jsonPath("$.revenueVisible").value(false))
                        .andExpect(jsonPath("$.revenue").value(nullValue()))
                        .andExpect(jsonPath("$.monthly").value(nullValue()))
                        .andExpect(jsonPath("$.daily[0].appointments").value(4))
                        .andExpect(jsonPath("$.daily[0].billed").value(nullValue()))
                        .andExpect(jsonPath("$.daily[0].collected").value(nullValue()));
            }
        }

        @Test
        void eachClinicSeesOnlyItsOwnNumbers() throws Exception {
            summary(ownerB)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.appointments.total").value(0))
                    .andExpect(jsonPath("$.newPatients").value(0))
                    .andExpect(jsonPath("$.revenue.billed").value(0.00))
                    .andExpect(jsonPath("$.revenue.collected").value(0.00));

            // Asking for clinic A's doctor from clinic B finds nothing.
            summary(ownerB, "doctorId", DOCTOR_A.toString())
                    .andExpect(jsonPath("$.appointments.total").value(0))
                    .andExpect(jsonPath("$.revenue.collected").value(0.00));
        }

        @Test
        void rejectsBadRangesAndUnsignedRequests() throws Exception {
            summary(ownerA, "from", TODAY.toString(), "to", YESTERDAY.toString()).andExpect(status().isBadRequest());
            summary(ownerA, "from", TODAY.minusDays(400).toString(), "to", TODAY.toString())
                    .andExpect(status().isBadRequest());
            summary(ownerA, "from", "15-03-2027").andExpect(status().isBadRequest());
            mockMvc.perform(get(SUMMARY)).andExpect(status().isUnauthorized());
            mockMvc.perform(get(CSV)).andExpect(status().isUnauthorized());
        }

        @Test
        void exportsTheDailyRowsAsCsv() throws Exception {
            String csv = mockMvc.perform(get(CSV)
                            .param("from", YESTERDAY.toString()).param("to", TODAY.toString())
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith("text/csv"))
                    .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"clinicpilot-daily-report-" + YESTERDAY + "-to-" + TODAY + ".csv\""))
                    .andReturn().getResponse().getContentAsString();

            assertThat(csv).isEqualTo(
                    "Date,Appointments,Completed,Cancelled,No-show,Billed (INR),Collected (INR)\r\n"
                            + YESTERDAY + ",0,0,0,0,0.00,0.00\r\n"
                            + TODAY + ",4,3,1,0,1700.00,800.00\r\n");
        }

        @Test
        void theCsvForNonOwnersHasNoMoneyColumns() throws Exception {
            String csv = mockMvc.perform(get(CSV).header(HttpHeaders.AUTHORIZATION, bearer(receptionistA)))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            assertThat(csv).isEqualTo("Date,Appointments,Completed,Cancelled,No-show\r\n" + TODAY + ",4,3,1,0\r\n");
        }

        @Test
        void theCsvRespectsTheDoctorFilter() throws Exception {
            String csv = mockMvc.perform(get(CSV).param("doctorId", DOCTOR_A2.toString())
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                    .andReturn().getResponse().getContentAsString();

            assertThat(csv).endsWith(TODAY + ",1,1,0,0,400.00,0.00\r\n");
        }
    }
}
