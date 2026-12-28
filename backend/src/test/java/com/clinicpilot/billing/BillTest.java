package com.clinicpilot.billing;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.clinicpilot.report.ReportCalculator.Day;
import com.clinicpilot.report.ReportCsv;

/** The money arithmetic of one visit, and the CSV export. Pure unit test: no database. */
class BillTest {

    private static Payment payment(String amount, boolean voided) {
        Payment payment = new Payment(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal(amount),
                Payment.Mode.CASH, null, Instant.parse("2027-03-15T04:30:00Z"), UUID.randomUUID());
        if (voided) {
            payment.voidPayment(UUID.randomUUID(), "Entered wrongly", Instant.parse("2027-03-15T04:31:00Z"));
        }
        return payment;
    }

    private static BigDecimal rupees(String amount) {
        return new BigDecimal(amount);
    }

    @Test
    void paidIsTheSumOfPaymentsThatHaveNotBeenVoided() {
        Bill bill = Bill.of(rupees("1000"), List.of(payment("300", false), payment("500", true), payment("200.50", false)));

        assertThat(bill.paid()).isEqualByComparingTo("500.50");
        assertThat(bill.pending()).isEqualByComparingTo("499.50");
    }

    @Test
    void aVisitWithNoPaymentsOwesItsWholeBill() {
        Bill bill = Bill.of(rupees("750"), List.of());

        assertThat(bill.paid()).isEqualByComparingTo("0");
        assertThat(bill.pending()).isEqualByComparingTo("750");
    }

    @Test
    void anUnbilledVisitOwesNothingAndCannotTakeAPayment() {
        Bill bill = Bill.of(null, List.of());

        assertThat(bill.pending()).isEqualByComparingTo("0");
        assertThat(bill.canAccept(rupees("1"))).isFalse();
    }

    @Test
    void pendingNeverGoesBelowZero() {
        assertThat(Bill.of(rupees("100"), List.of(payment("150", false))).pending()).isEqualByComparingTo("0");
    }

    @Test
    void aPaymentIsAcceptedUpToExactlyWhatIsOwed() {
        Bill bill = Bill.of(rupees("500"), List.of(payment("200", false)));

        assertThat(bill.canAccept(rupees("299.99"))).isTrue();
        assertThat(bill.canAccept(rupees("300"))).isTrue();
        assertThat(bill.canAccept(rupees("300.01"))).isFalse();
    }

    @Test
    void voidingAPaymentMakesRoomForItsReplacement() {
        Bill beforeVoid = Bill.of(rupees("500"), List.of(payment("500", false)));
        Bill afterVoid = Bill.of(rupees("500"), List.of(payment("500", true)));

        assertThat(beforeVoid.canAccept(rupees("300"))).isFalse();
        assertThat(afterVoid.canAccept(rupees("300"))).isTrue();
    }

    @Test
    void aBillCannotBeLoweredBelowWhatHasBeenReceived() {
        Bill bill = Bill.of(rupees("500"), List.of(payment("300", false)));

        assertThat(bill.canBeBilledAt(rupees("300"))).isTrue();
        assertThat(bill.canBeBilledAt(rupees("299.99"))).isFalse();
        assertThat(bill.canBeBilledAt(rupees("800"))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.01", "1", "500.50", "9999999.99"})
    void acceptsRupeesAndWholePaise(String amount) {
        assertThat(Bill.isValidAmount(rupees(amount), false)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "-1", "10.005", "10000000"})
    void rejectsZeroNegativeFractionalPaiseAndOversizedPayments(String amount) {
        assertThat(Bill.isValidAmount(rupees(amount), false)).isFalse();
    }

    @Test
    void zeroIsAValidBillButNotAValidPayment() {
        assertThat(Bill.isValidAmount(rupees("0"), true)).isTrue();
        assertThat(Bill.isValidAmount(rupees("0"), false)).isFalse();
        assertThat(Bill.isValidAmount(null, true)).isFalse();
    }

    // -- CSV -----------------------------------------------------------------

    private static final List<Day> DAYS = List.of(
            new Day(java.time.LocalDate.of(2027, 3, 15), 5, 3, 1, 1, rupees("1500.00"), rupees("1200.50")),
            new Day(java.time.LocalDate.of(2027, 3, 16), 0, 0, 0, 0, rupees("0.00"), rupees("0.00")));

    @Test
    void csvHasAHeaderAndOneRowPerDayWithPlainNumbers() {
        assertThat(ReportCsv.daily(DAYS, true)).isEqualTo(
                "Date,Appointments,Completed,Cancelled,No-show,Billed (INR),Collected (INR)\r\n"
                        + "2027-03-15,5,3,1,1,1500.00,1200.50\r\n"
                        + "2027-03-16,0,0,0,0,0.00,0.00\r\n");
    }

    @Test
    void csvLeavesOutMoneyColumnsForStaffWhoMayNotSeeRevenue() {
        String csv = ReportCsv.daily(DAYS, false);

        assertThat(csv).isEqualTo(
                "Date,Appointments,Completed,Cancelled,No-show\r\n"
                        + "2027-03-15,5,3,1,1\r\n"
                        + "2027-03-16,0,0,0,0\r\n");
        assertThat(csv).doesNotContain("1500").doesNotContain("INR");
    }

    @Test
    void csvForAnEmptyRangeIsJustTheHeader() {
        assertThat(ReportCsv.daily(List.of(), true))
                .isEqualTo("Date,Appointments,Completed,Cancelled,No-show,Billed (INR),Collected (INR)\r\n");
    }
}
