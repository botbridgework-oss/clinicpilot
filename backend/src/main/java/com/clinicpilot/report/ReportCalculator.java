package com.clinicpilot.report;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.clinicpilot.appointment.AppointmentStatus;
import com.clinicpilot.billing.Payment;

/**
 * Every figure on the reports dashboard is computed here, from plain facts
 * read out of the database. No SQL and no Spring, so each rule can be tested
 * directly.
 *
 * <h2>Definitions</h2>
 * <ul>
 *   <li><b>Appointments</b>: visits whose appointment date is in the range,
 *       whatever their status. Completed, cancelled and no-show are counted
 *       from the same set.</li>
 *   <li><b>Billed</b>: the bill amounts of visits in the range, by
 *       appointment date. Cancelled and no-show visits are left out.</li>
 *   <li><b>Collected</b>: payments received in the range, by the date the
 *       payment was taken, that have not been voided. It is built only from
 *       payment records, never from bills: a bill that nobody has paid adds
 *       nothing here.</li>
 *   <li><b>Pending</b>: for each billed visit in the range, the bill minus
 *       everything received for that visit so far (on any date), never below
 *       zero.</li>
 * </ul>
 *
 * Because billed follows the visit date and collected follows the payment
 * date, the two need not match for a given day: a visit billed on Monday and
 * paid on Tuesday is Monday's billing and Tuesday's collection.
 */
public final class ReportCalculator {

    /** How many months the monthly trend covers, ending with the month of the range's last day. */
    public static final int TREND_MONTHS = 12;

    private ReportCalculator() {
    }

    /** One visit. {@code billed} is null when the visit has not been billed. */
    public record Visit(UUID id, LocalDate date, AppointmentStatus status, BigDecimal billed) {

        boolean isBillable() {
            return billed != null && status != AppointmentStatus.CANCELLED && status != AppointmentStatus.NO_SHOW;
        }
    }

    /** One payment record, voided or not. */
    public record PaymentFact(UUID visitId, BigDecimal amount, Payment.Mode mode, Instant paidAt, boolean voided) {
    }

    public record AppointmentCounts(int total, int completed, int cancelled, int noShow) {
    }

    public record Money(BigDecimal billed, BigDecimal collected, BigDecimal pending,
                        Map<Payment.Mode, BigDecimal> collectedByMode) {
    }

    public record Day(LocalDate date, int appointments, int completed, int cancelled, int noShow,
                      BigDecimal billed, BigDecimal collected) {
    }

    public record Month(YearMonth month, BigDecimal billed, BigDecimal collected) {
    }

    public record Result(AppointmentCounts appointments, Money money, List<Day> daily, List<Month> monthly) {
    }

    /**
     * @param visits   visits to consider; those outside the range and the trend months are ignored
     * @param payments payment records to consider, including voided ones and
     *                 payments for visits outside the range
     * @param from     first day of the range, inclusive
     * @param to       last day of the range, inclusive
     * @param zone     the clinic's time zone, which decides the calendar day a payment falls on
     */
    public static Result calculate(List<Visit> visits, List<PaymentFact> payments,
                                   LocalDate from, LocalDate to, ZoneId zone) {
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("The range ends before it starts");
        }

        // One row per day and per month, so days with nothing still appear as zero.
        Map<LocalDate, DayTotals> days = new HashMap<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            days.put(date, new DayTotals());
        }
        YearMonth lastMonth = YearMonth.from(to);
        Map<YearMonth, MonthTotals> months = new HashMap<>();
        for (int i = 0; i < TREND_MONTHS; i++) {
            months.put(lastMonth.minusMonths(i), new MonthTotals());
        }

        // Received so far per visit, on any date: what "pending" is measured against.
        Map<UUID, BigDecimal> receivedByVisit = new HashMap<>();
        Map<Payment.Mode, BigDecimal> collectedByMode = new EnumMap<>(Payment.Mode.class);
        for (Payment.Mode mode : Payment.Mode.values()) {
            collectedByMode.put(mode, BigDecimal.ZERO);
        }
        BigDecimal collected = BigDecimal.ZERO;

        for (PaymentFact payment : payments) {
            if (payment.voided()) {
                continue;
            }
            receivedByVisit.merge(payment.visitId(), payment.amount(), BigDecimal::add);

            LocalDate paidOn = payment.paidAt().atZone(zone).toLocalDate();
            DayTotals day = days.get(paidOn);
            if (day != null) {
                day.collected = day.collected.add(payment.amount());
                collected = collected.add(payment.amount());
                collectedByMode.merge(payment.mode(), payment.amount(), BigDecimal::add);
            }
            MonthTotals month = months.get(YearMonth.from(paidOn));
            if (month != null) {
                month.collected = month.collected.add(payment.amount());
            }
        }

        int total = 0;
        int completed = 0;
        int cancelled = 0;
        int noShow = 0;
        BigDecimal billed = BigDecimal.ZERO;
        BigDecimal pending = BigDecimal.ZERO;

        for (Visit visit : visits) {
            MonthTotals month = months.get(YearMonth.from(visit.date()));
            if (month != null && visit.isBillable()) {
                month.billed = month.billed.add(visit.billed());
            }

            DayTotals day = days.get(visit.date());
            if (day == null) {
                continue;
            }
            total++;
            day.appointments++;
            switch (visit.status()) {
                case COMPLETED -> {
                    completed++;
                    day.completed++;
                }
                case CANCELLED -> {
                    cancelled++;
                    day.cancelled++;
                }
                case NO_SHOW -> {
                    noShow++;
                    day.noShow++;
                }
                default -> {
                }
            }
            if (visit.isBillable()) {
                billed = billed.add(visit.billed());
                day.billed = day.billed.add(visit.billed());
                BigDecimal received = receivedByVisit.getOrDefault(visit.id(), BigDecimal.ZERO);
                pending = pending.add(visit.billed().subtract(received).max(BigDecimal.ZERO));
            }
        }

        List<Day> daily = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            DayTotals day = days.get(date);
            daily.add(new Day(date, day.appointments, day.completed, day.cancelled, day.noShow,
                    money(day.billed), money(day.collected)));
        }
        List<Month> monthly = new ArrayList<>();
        for (int i = TREND_MONTHS - 1; i >= 0; i--) {
            YearMonth month = lastMonth.minusMonths(i);
            MonthTotals totals = months.get(month);
            monthly.add(new Month(month, money(totals.billed), money(totals.collected)));
        }

        collectedByMode.replaceAll((mode, amount) -> money(amount));
        return new Result(
                new AppointmentCounts(total, completed, cancelled, noShow),
                new Money(money(billed), money(collected), money(pending), collectedByMode),
                daily,
                monthly);
    }

    /** The first day whose data the calculation needs: the range, or the first trend month if earlier. */
    public static LocalDate earliestDateNeeded(LocalDate from, LocalDate to) {
        LocalDate trendStart = YearMonth.from(to).minusMonths(TREND_MONTHS - 1L).atDay(1);
        return trendStart.isBefore(from) ? trendStart : from;
    }

    /** Amounts always carry two decimal places, so 500 and 500.00 never differ in output. */
    private static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, java.math.RoundingMode.UNNECESSARY);
    }

    private static final class DayTotals {
        int appointments;
        int completed;
        int cancelled;
        int noShow;
        BigDecimal billed = BigDecimal.ZERO;
        BigDecimal collected = BigDecimal.ZERO;
    }

    private static final class MonthTotals {
        BigDecimal billed = BigDecimal.ZERO;
        BigDecimal collected = BigDecimal.ZERO;
    }
}
