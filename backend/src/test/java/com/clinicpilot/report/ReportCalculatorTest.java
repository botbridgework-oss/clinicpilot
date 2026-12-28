package com.clinicpilot.report;

import static com.clinicpilot.appointment.AppointmentStatus.BOOKED;
import static com.clinicpilot.appointment.AppointmentStatus.CANCELLED;
import static com.clinicpilot.appointment.AppointmentStatus.CHECKED_IN;
import static com.clinicpilot.appointment.AppointmentStatus.COMPLETED;
import static com.clinicpilot.appointment.AppointmentStatus.IN_CONSULTATION;
import static com.clinicpilot.appointment.AppointmentStatus.NO_SHOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.clinicpilot.appointment.AppointmentStatus;
import com.clinicpilot.billing.Payment.Mode;
import com.clinicpilot.report.ReportCalculator.Day;
import com.clinicpilot.report.ReportCalculator.Month;
import com.clinicpilot.report.ReportCalculator.PaymentFact;
import com.clinicpilot.report.ReportCalculator.Result;
import com.clinicpilot.report.ReportCalculator.Visit;

/**
 * Every figure on the reports dashboard, checked against hand-worked
 * examples. Pure unit test: no database. All data is synthetic.
 */
class ReportCalculatorTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final LocalDate MON = LocalDate.of(2027, 3, 15);
    private static final LocalDate TUE = MON.plusDays(1);
    private static final LocalDate WED = MON.plusDays(2);

    private final List<Visit> visits = new ArrayList<>();
    private final List<PaymentFact> payments = new ArrayList<>();

    private UUID visit(LocalDate date, AppointmentStatus status, String billed) {
        UUID id = UUID.randomUUID();
        visits.add(new Visit(id, date, status, billed == null ? null : new BigDecimal(billed)));
        return id;
    }

    /** A payment taken at the given wall-clock time in India. */
    private void paid(UUID visitId, String amount, Mode mode, LocalDate date, String time) {
        payments.add(new PaymentFact(visitId, new BigDecimal(amount), mode, instant(date, time), false));
    }

    private void voided(UUID visitId, String amount, LocalDate date) {
        payments.add(new PaymentFact(visitId, new BigDecimal(amount), Mode.CASH, instant(date, "10:00"), true));
    }

    private static Instant instant(LocalDate date, String time) {
        return date.atTime(java.time.LocalTime.parse(time)).atZone(INDIA).toInstant();
    }

    private Result report(LocalDate from, LocalDate to) {
        return ReportCalculator.calculate(visits, payments, from, to, INDIA);
    }

    private static BigDecimal rupees(String amount) {
        return new BigDecimal(amount);
    }

    // -- appointment counts --------------------------------------------------

    @Nested
    class AppointmentCounts {

        @Test
        void countsEveryVisitInTheRangeAndBreaksOutTheOutcomes() {
            visit(MON, COMPLETED, "500");
            visit(MON, COMPLETED, null);
            visit(MON, CANCELLED, null);
            visit(MON, NO_SHOW, null);
            visit(MON, BOOKED, null);
            visit(MON, CHECKED_IN, null);
            visit(MON, IN_CONSULTATION, null);

            var counts = report(MON, MON).appointments();

            assertThat(counts.total()).isEqualTo(7);
            assertThat(counts.completed()).isEqualTo(2);
            assertThat(counts.cancelled()).isEqualTo(1);
            assertThat(counts.noShow()).isEqualTo(1);
        }

        @Test
        void ignoresVisitsOutsideTheRange() {
            visit(MON.minusDays(1), COMPLETED, "500");
            visit(MON, COMPLETED, "500");
            visit(TUE, CANCELLED, null);
            visit(WED, COMPLETED, "500");

            var counts = report(MON, TUE).appointments();

            assertThat(counts.total()).isEqualTo(2);
            assertThat(counts.completed()).isEqualTo(1);
            assertThat(counts.cancelled()).isEqualTo(1);
        }

        @Test
        void anEmptyClinicReportsZerosNotNothing() {
            Result result = report(MON, WED);

            assertThat(result.appointments()).isEqualTo(new ReportCalculator.AppointmentCounts(0, 0, 0, 0));
            assertThat(result.money().billed()).isEqualByComparingTo("0");
            assertThat(result.money().collected()).isEqualByComparingTo("0");
            assertThat(result.money().pending()).isEqualByComparingTo("0");
            assertThat(result.daily()).hasSize(3).allSatisfy(day -> {
                assertThat(day.appointments()).isZero();
                assertThat(day.billed()).isEqualByComparingTo("0");
                assertThat(day.collected()).isEqualByComparingTo("0");
            });
        }
    }

    // -- billed ----------------------------------------------------------------

    @Nested
    class Billed {

        @Test
        void sumsTheBillsOfVisitsInTheRangeByAppointmentDate() {
            visit(MON, COMPLETED, "500.00");
            visit(MON, CHECKED_IN, "300.50");
            visit(TUE, COMPLETED, "200");
            visit(WED, COMPLETED, "999");   // outside the range

            assertThat(report(MON, TUE).money().billed()).isEqualByComparingTo("1000.50");
        }

        @Test
        void leavesOutUnbilledCancelledAndNoShowVisits() {
            visit(MON, COMPLETED, "500");
            visit(MON, COMPLETED, null);          // not billed yet
            visit(MON, CANCELLED, "400");         // billed, then cancelled
            visit(MON, NO_SHOW, "300");

            assertThat(report(MON, MON).money().billed()).isEqualByComparingTo("500");
        }

        @Test
        void aFreeVisitIsBilledAtZero() {
            visit(MON, COMPLETED, "0.00");
            visit(MON, COMPLETED, "250");

            Result result = report(MON, MON);

            assertThat(result.money().billed()).isEqualByComparingTo("250");
            assertThat(result.money().pending()).isEqualByComparingTo("250");
        }
    }

    // -- collected -------------------------------------------------------------

    @Nested
    class Collected {

        @Test
        void isTheSumOfPaymentRecordsTakenInTheRange() {
            UUID first = visit(MON, COMPLETED, "500");
            UUID second = visit(MON, COMPLETED, "300");
            paid(first, "500", Mode.UPI, MON, "10:30");
            paid(second, "100", Mode.CASH, MON, "11:00");

            assertThat(report(MON, MON).money().collected()).isEqualByComparingTo("600");
        }

        @Test
        void aBillWithNoPaymentAddsNothingToCollected() {
            // The heart of the matter: billing is not collection.
            visit(MON, COMPLETED, "500");
            visit(MON, COMPLETED, "750");

            Result result = report(MON, MON);

            assertThat(result.money().billed()).isEqualByComparingTo("1250");
            assertThat(result.money().collected()).isEqualByComparingTo("0");
            assertThat(result.money().pending()).isEqualByComparingTo("1250");
        }

        @Test
        void voidedPaymentsCountForNothing() {
            UUID visit = visit(MON, COMPLETED, "500");
            voided(visit, "500", MON);                      // entered wrongly
            paid(visit, "300", Mode.CASH, MON, "10:05");    // the correction

            Result result = report(MON, MON);

            assertThat(result.money().collected()).isEqualByComparingTo("300");
            assertThat(result.money().pending()).isEqualByComparingTo("200");
            assertThat(result.money().collectedByMode().get(Mode.CASH)).isEqualByComparingTo("300");
        }

        @Test
        void followsThePaymentDateNotTheAppointmentDate() {
            UUID mondayVisit = visit(MON, COMPLETED, "500");
            paid(mondayVisit, "500", Mode.CASH, TUE, "09:15");   // paid the next day

            assertThat(report(MON, MON).money().collected()).isEqualByComparingTo("0");
            assertThat(report(TUE, TUE).money().collected()).isEqualByComparingTo("500");
            assertThat(report(MON, TUE).money().collected()).isEqualByComparingTo("500");
            // Monday's bill is still Monday's billing.
            assertThat(report(TUE, TUE).money().billed()).isEqualByComparingTo("0");
        }

        @Test
        void usesTheIndianCalendarDayOfThePayment() {
            UUID visit = visit(MON, COMPLETED, "1000");
            // 00:30 on Tuesday in India is still Monday evening in UTC.
            paid(visit, "400", Mode.UPI, TUE, "00:30");
            // 23:45 on Monday in India.
            paid(visit, "600", Mode.UPI, MON, "23:45");

            assertThat(report(MON, MON).money().collected()).isEqualByComparingTo("600");
            assertThat(report(TUE, TUE).money().collected()).isEqualByComparingTo("400");
        }

        @Test
        void splitsCollectedByPaymentMode() {
            UUID visit = visit(MON, COMPLETED, "1000");
            paid(visit, "400", Mode.CASH, MON, "10:00");
            paid(visit, "350.50", Mode.UPI, MON, "10:01");
            paid(visit, "100", Mode.UPI, MON, "10:02");
            paid(visit, "50", Mode.CASH, TUE, "10:00");   // outside the range

            var byMode = report(MON, MON).money().collectedByMode();

            assertThat(byMode.get(Mode.CASH)).isEqualByComparingTo("400");
            assertThat(byMode.get(Mode.UPI)).isEqualByComparingTo("450.50");
            assertThat(byMode.get(Mode.CARD)).isEqualByComparingTo("0");
            assertThat(byMode.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add))
                    .isEqualByComparingTo(report(MON, MON).money().collected());
        }

        @Test
        void moneyReceivedForAVisitThatWasLaterCancelledIsStillCollected() {
            // Cash in the drawer is cash in the drawer; a refund is recorded by voiding.
            UUID visit = visit(MON, CANCELLED, "500");
            paid(visit, "500", Mode.CASH, MON, "09:00");

            Result result = report(MON, MON);

            assertThat(result.money().collected()).isEqualByComparingTo("500");
            assertThat(result.money().billed()).isEqualByComparingTo("0");
            assertThat(result.money().pending()).isEqualByComparingTo("0");
        }

        @Test
        void paymentsForVisitsOutsideTheRangeCountByTheirOwnDate() {
            UUID lastWeek = visit(MON.minusDays(7), COMPLETED, "800");
            paid(lastWeek, "800", Mode.CARD, MON, "12:00");

            Result result = report(MON, MON);

            assertThat(result.appointments().total()).isZero();
            assertThat(result.money().collected()).isEqualByComparingTo("800");
        }
    }

    // -- pending ---------------------------------------------------------------

    @Nested
    class Pending {

        @Test
        void isWhatIsStillOwedOnEachBilledVisitInTheRange() {
            UUID paidInFull = visit(MON, COMPLETED, "500");
            UUID partPaid = visit(MON, COMPLETED, "800");
            visit(MON, COMPLETED, "300");                  // nothing paid
            visit(MON, COMPLETED, null);                   // not billed: owes nothing yet
            paid(paidInFull, "500", Mode.CASH, MON, "10:00");
            paid(partPaid, "300", Mode.CASH, MON, "10:30");

            assertThat(report(MON, MON).money().pending()).isEqualByComparingTo("800");   // 0 + 500 + 300
        }

        @Test
        void countsPaymentsMadeOnAnyDate() {
            UUID visit = visit(MON, COMPLETED, "1000");
            paid(visit, "200", Mode.UPI, MON.minusDays(2), "18:00");   // advance
            paid(visit, "300", Mode.CASH, WED, "09:00");              // settled later

            // Looking at Monday alone, nothing was collected that day, but only 500 is still owed.
            Result monday = report(MON, MON);
            assertThat(monday.money().collected()).isEqualByComparingTo("0");
            assertThat(monday.money().pending()).isEqualByComparingTo("500");
        }

        @Test
        void neverGoesBelowZeroAndOneVisitsSurplusDoesNotOffsetAnother() {
            UUID overpaid = visit(MON, COMPLETED, "500");
            visit(MON, COMPLETED, "400");
            paid(overpaid, "700", Mode.CASH, MON, "10:00");   // cannot happen through the app; data is data

            assertThat(report(MON, MON).money().pending()).isEqualByComparingTo("400");
        }

        @Test
        void ignoresCancelledAndNoShowVisits() {
            visit(MON, CANCELLED, "500");
            visit(MON, NO_SHOW, "500");

            assertThat(report(MON, MON).money().pending()).isEqualByComparingTo("0");
        }

        @Test
        void billedEqualsCollectedPlusPendingWhenEverythingHappensInsideTheRange() {
            UUID a = visit(MON, COMPLETED, "500");
            UUID b = visit(TUE, COMPLETED, "750.25");
            visit(WED, CHECKED_IN, "320");
            paid(a, "500", Mode.CASH, MON, "10:00");
            paid(b, "250.25", Mode.UPI, TUE, "10:00");
            voided(b, "500", TUE);

            var money = report(MON, WED).money();

            assertThat(money.billed()).isEqualByComparingTo("1570.25");
            assertThat(money.collected()).isEqualByComparingTo("750.25");
            assertThat(money.pending()).isEqualByComparingTo("820.00");
            assertThat(money.collected().add(money.pending())).isEqualByComparingTo(money.billed());
        }
    }

    // -- daily trend -----------------------------------------------------------

    @Nested
    class DailyTrend {

        @Test
        void hasOneRowPerDayInOrderIncludingDaysWithNothing() {
            visit(MON, COMPLETED, "500");
            visit(WED, COMPLETED, "300");

            List<Day> daily = report(MON, WED).daily();

            assertThat(daily).extracting(Day::date).containsExactly(MON, TUE, WED);
            assertThat(daily).extracting(Day::appointments).containsExactly(1, 0, 1);
            assertThat(daily.get(1).billed()).isEqualByComparingTo("0");
        }

        @Test
        void putsBillingOnTheVisitDayAndCollectionOnThePaymentDay() {
            UUID monday = visit(MON, COMPLETED, "500");
            UUID tuesday = visit(TUE, COMPLETED, "300");
            visit(TUE, CANCELLED, null);
            visit(TUE, NO_SHOW, null);
            paid(monday, "200", Mode.CASH, MON, "10:00");
            paid(monday, "300", Mode.CASH, TUE, "10:00");
            paid(tuesday, "300", Mode.UPI, TUE, "11:00");

            List<Day> daily = report(MON, TUE).daily();

            Day mon = daily.get(0);
            assertThat(mon.billed()).isEqualByComparingTo("500");
            assertThat(mon.collected()).isEqualByComparingTo("200");
            assertThat(mon.completed()).isEqualTo(1);

            Day tue = daily.get(1);
            assertThat(tue.appointments()).isEqualTo(3);
            assertThat(tue.completed()).isEqualTo(1);
            assertThat(tue.cancelled()).isEqualTo(1);
            assertThat(tue.noShow()).isEqualTo(1);
            assertThat(tue.billed()).isEqualByComparingTo("300");
            assertThat(tue.collected()).isEqualByComparingTo("600");
        }

        @Test
        void dailyRowsAddUpToTheHeadlineTotals() {
            for (int i = 0; i < 10; i++) {
                LocalDate date = MON.plusDays(i % 5);
                UUID id = visit(date, i % 4 == 0 ? CANCELLED : COMPLETED, String.valueOf(100 + i * 37));
                if (i % 3 != 0) {
                    paid(id, String.valueOf(50 + i * 11), i % 2 == 0 ? Mode.CASH : Mode.UPI, date.plusDays(i % 2), "10:00");
                }
            }

            Result result = report(MON, MON.plusDays(4));

            assertThat(result.daily().stream().map(Day::billed).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .isEqualByComparingTo(result.money().billed());
            assertThat(result.daily().stream().map(Day::collected).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .isEqualByComparingTo(result.money().collected());
            assertThat(result.daily().stream().mapToInt(Day::appointments).sum())
                    .isEqualTo(result.appointments().total());
            assertThat(result.daily().stream().mapToInt(Day::cancelled).sum())
                    .isEqualTo(result.appointments().cancelled());
        }

        @Test
        void aSingleDayRangeHasOneRow() {
            assertThat(report(MON, MON).daily()).hasSize(1);
        }
    }

    // -- monthly trend ---------------------------------------------------------

    @Nested
    class MonthlyTrend {

        @Test
        void coversTheTwelveMonthsEndingWithTheMonthOfTheLastDayOldestFirst() {
            List<Month> monthly = report(MON, MON).monthly();

            assertThat(monthly).hasSize(12);
            assertThat(monthly.get(0).month()).isEqualTo(YearMonth.of(2026, 4));
            assertThat(monthly.get(11).month()).isEqualTo(YearMonth.of(2027, 3));
            assertThat(monthly).allSatisfy(month -> {
                assertThat(month.billed()).isEqualByComparingTo("0");
                assertThat(month.collected()).isEqualByComparingTo("0");
            });
        }

        @Test
        void totalsEachMonthEvenOutsideTheSelectedRange() {
            UUID january = visit(LocalDate.of(2027, 1, 20), COMPLETED, "400");
            UUID februaryA = visit(LocalDate.of(2027, 2, 3), COMPLETED, "500");
            visit(LocalDate.of(2027, 2, 27), COMPLETED, "250");
            visit(LocalDate.of(2027, 2, 10), CANCELLED, "999");
            paid(january, "400", Mode.CASH, LocalDate.of(2027, 1, 20), "10:00");
            paid(februaryA, "300", Mode.UPI, LocalDate.of(2027, 2, 3), "10:00");
            paid(februaryA, "200", Mode.UPI, LocalDate.of(2027, 3, 1), "10:00");   // settled in March
            voided(februaryA, "500", LocalDate.of(2027, 2, 3));

            List<Month> monthly = report(MON, MON).monthly();   // the selected range is one day in March

            Month jan = monthly.get(9);
            Month feb = monthly.get(10);
            Month mar = monthly.get(11);
            assertThat(jan.month()).isEqualTo(YearMonth.of(2027, 1));
            assertThat(jan.billed()).isEqualByComparingTo("400");
            assertThat(jan.collected()).isEqualByComparingTo("400");
            assertThat(feb.billed()).isEqualByComparingTo("750");
            assertThat(feb.collected()).isEqualByComparingTo("300");
            assertThat(mar.billed()).isEqualByComparingTo("0");
            assertThat(mar.collected()).isEqualByComparingTo("200");
        }

        @Test
        void ignoresAnythingOlderThanTwelveMonths() {
            UUID old = visit(LocalDate.of(2026, 3, 31), COMPLETED, "500");
            paid(old, "500", Mode.CASH, LocalDate.of(2026, 3, 31), "10:00");

            assertThat(report(MON, MON).monthly()).allSatisfy(month ->
                    assertThat(month.billed().add(month.collected())).isEqualByComparingTo("0"));
        }

        @Test
        void aPaymentJustAfterMidnightOnTheFirstBelongsToTheNewMonth() {
            UUID visit = visit(LocalDate.of(2027, 2, 28), COMPLETED, "500");
            paid(visit, "500", Mode.CASH, LocalDate.of(2027, 3, 1), "00:10");   // still 28 Feb in UTC

            List<Month> monthly = report(MON, MON).monthly();

            assertThat(monthly.get(10).collected()).isEqualByComparingTo("0");
            assertThat(monthly.get(11).collected()).isEqualByComparingTo("500");
        }

        @Test
        void tellsTheLoaderHowFarBackToRead() {
            assertThat(ReportCalculator.earliestDateNeeded(MON, MON)).isEqualTo(LocalDate.of(2026, 4, 1));
            // A range reaching further back than the trend wins.
            assertThat(ReportCalculator.earliestDateNeeded(LocalDate.of(2026, 3, 20), MON))
                    .isEqualTo(LocalDate.of(2026, 3, 20));
        }
    }

    // -- edges -----------------------------------------------------------------

    @Test
    void amountsAlwaysCarryTwoDecimalPlaces() {
        UUID visit = visit(MON, COMPLETED, "500");
        paid(visit, "123.4", Mode.CASH, MON, "10:00");

        Result result = report(MON, MON);

        assertThat(result.money().billed()).isEqualTo(rupees("500.00"));
        assertThat(result.money().collected()).isEqualTo(rupees("123.40"));
        assertThat(result.money().pending()).isEqualTo(rupees("376.60"));
        assertThat(result.daily().get(0).collected()).isEqualTo(rupees("123.40"));
    }

    @Test
    void paiseAreAddedExactlyWithNoFloatingPointDrift() {
        UUID visit = visit(MON, COMPLETED, "10");
        for (int i = 0; i < 30; i++) {
            paid(visit, "0.10", Mode.CASH, MON, "10:00");
        }

        assertThat(report(MON, MON).money().collected()).isEqualTo(rupees("3.00"));
    }

    @Test
    void rejectsARangeThatEndsBeforeItStarts() {
        assertThatThrownBy(() -> report(TUE, MON)).isInstanceOf(IllegalArgumentException.class);
    }
}
