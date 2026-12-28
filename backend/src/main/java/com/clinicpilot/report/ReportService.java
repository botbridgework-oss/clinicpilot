package com.clinicpilot.report;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.appointment.AppointmentStatus;
import com.clinicpilot.billing.Payment;
import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.config.ClockConfig;
import com.clinicpilot.report.ReportCalculator.Day;
import com.clinicpilot.report.ReportCalculator.PaymentFact;
import com.clinicpilot.report.ReportCalculator.Result;
import com.clinicpilot.report.ReportCalculator.Visit;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.security.tenant.TenantContext;

/**
 * Reads the facts a report needs for the current clinic and hands them to
 * {@link ReportCalculator}. Appointment and patient counts are for all staff;
 * money figures are for the clinic owner only and are left out for everyone
 * else, here on the server rather than in the browser.
 */
@Service
public class ReportService {

    static final int MAX_RANGE_DAYS = 366;

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public ReportService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Both dates default to today. {@code doctorId} narrows everything except new patients. */
    @Transactional(readOnly = true)
    public ReportResponse summary(LocalDate from, LocalDate to, UUID doctorId, CurrentUser user) {
        LocalDate today = LocalDate.now(clock);
        LocalDate start = from != null ? from : (to != null ? to : today);
        LocalDate end = to != null ? to : start;
        if (end.isBefore(start)) {
            throw new InvalidFieldException("to", "End date must not be before the start date");
        }
        if (ChronoUnit.DAYS.between(start, end) >= MAX_RANGE_DAYS) {
            throw new InvalidFieldException("to", "The date range can cover at most " + MAX_RANGE_DAYS + " days");
        }
        UUID clinicId = TenantContext.require();
        LocalDate dataFrom = ReportCalculator.earliestDateNeeded(start, end);

        Result result = ReportCalculator.calculate(
                loadVisits(clinicId, dataFrom, end, doctorId),
                loadPayments(clinicId, dataFrom, end, doctorId),
                start, end, ClockConfig.CLINIC_ZONE);
        int newPatients = countNewPatients(clinicId, start, end);

        boolean seesMoney = canSeeRevenue(user);
        List<DayRow> daily = result.daily().stream()
                .map(day -> new DayRow(day.date(), day.appointments(), day.completed(), day.cancelled(), day.noShow(),
                        seesMoney ? day.billed() : null, seesMoney ? day.collected() : null))
                .toList();
        List<MonthRow> monthly = seesMoney
                ? result.monthly().stream()
                        .map(month -> new MonthRow(month.month().toString(), month.billed(), month.collected()))
                        .toList()
                : null;
        RevenueSummary revenue = seesMoney
                ? new RevenueSummary(result.money().billed(), result.money().collected(), result.money().pending(),
                        result.money().collectedByMode())
                : null;

        return new ReportResponse(start, end, doctorId,
                new AppointmentSummary(result.appointments().total(), result.appointments().completed(),
                        result.appointments().cancelled(), result.appointments().noShow()),
                newPatients, loadRecalls(clinicId, start, end, doctorId), seesMoney, revenue, daily, monthly);
    }

    /** The daily rows of the same report, as CSV. */
    @Transactional(readOnly = true)
    public String dailyCsv(LocalDate from, LocalDate to, UUID doctorId, CurrentUser user) {
        ReportResponse report = summary(from, to, doctorId, user);
        List<Day> days = report.daily().stream()
                .map(row -> new Day(row.date(), row.appointments(), row.completed(), row.cancelled(), row.noShow(),
                        row.billed(), row.collected()))
                .toList();
        return ReportCsv.daily(days, report.revenueVisible());
    }

    /** Revenue is the clinic owner's to see. */
    static boolean canSeeRevenue(CurrentUser user) {
        return user.isDoctor() && user.owner();
    }

    private List<Visit> loadVisits(UUID clinicId, LocalDate from, LocalDate to, UUID doctorId) {
        StringBuilder sql = new StringBuilder("""
                select id, appointment_date, status, billed_amount
                from appointments
                where clinic_id = ? and appointment_date between ? and ?
                """);
        List<Object> args = new ArrayList<>(List.of(clinicId, Date.valueOf(from), Date.valueOf(to)));
        if (doctorId != null) {
            sql.append(" and doctor_id = ?");
            args.add(doctorId);
        }
        return jdbc.query(sql.toString(), (rs, n) -> new Visit(
                rs.getObject("id", UUID.class),
                rs.getDate("appointment_date").toLocalDate(),
                AppointmentStatus.valueOf(rs.getString("status")),
                rs.getBigDecimal("billed_amount")), args.toArray());
    }

    /**
     * Payment records taken in the period, plus every payment for a visit in
     * the period whenever it was taken (needed to work out what is pending).
     * Voided payments are read too; the calculator decides what counts.
     */
    private List<PaymentFact> loadPayments(UUID clinicId, LocalDate from, LocalDate to, UUID doctorId) {
        Instant periodStart = from.atStartOfDay(ClockConfig.CLINIC_ZONE).toInstant();
        Instant periodEnd = to.plusDays(1).atStartOfDay(ClockConfig.CLINIC_ZONE).toInstant();
        StringBuilder sql = new StringBuilder("""
                select p.appointment_id, p.amount, p.mode, p.paid_at, p.voided_at
                from payments p
                join appointments a on a.clinic_id = p.clinic_id and a.id = p.appointment_id
                where p.clinic_id = ?
                  and ((p.paid_at >= ? and p.paid_at < ?) or a.appointment_date between ? and ?)
                """);
        List<Object> args = new ArrayList<>(List.of(clinicId, Timestamp.from(periodStart), Timestamp.from(periodEnd),
                Date.valueOf(from), Date.valueOf(to)));
        if (doctorId != null) {
            sql.append(" and a.doctor_id = ?");
            args.add(doctorId);
        }
        return jdbc.query(sql.toString(), (rs, n) -> new PaymentFact(
                rs.getObject("appointment_id", UUID.class),
                rs.getBigDecimal("amount"),
                Payment.Mode.valueOf(rs.getString("mode")),
                rs.getTimestamp("paid_at").toInstant(),
                rs.getTimestamp("voided_at") != null), args.toArray());
    }

    /**
     * How the follow-ups due in the range turned out, as things stand now. A
     * follow-up belongs to the range by its follow-up date and to the doctor
     * who asked for it, and every figure is counted from that one set. As in
     * {@code patient_recall_status}, the patient's later appointments are
     * those on a later date than the visit that asked for the follow-up.
     */
    private RecallSummary loadRecalls(UUID clinicId, LocalDate from, LocalDate to, UUID doctorId) {
        StringBuilder sql = new StringBuilder("""
                select count(*) as due,
                       count(*) filter (where reminded) as reminded,
                       count(*) filter (where booked) as booked,
                       count(*) filter (where returned) as completed,
                       count(*) filter (where closed and not returned) as closed_without_visit
                from (select r.closed_at is not null as closed,
                             exists (select 1 from notifications n
                                     where n.clinic_id = r.clinic_id and n.appointment_id = r.appointment_id
                                       and n.type = 'FOLLOW_UP'
                                       and n.status in ('SENT', 'DELIVERED', 'READ')) as reminded,
                             exists (select 1 from appointments l
                                     where l.clinic_id = r.clinic_id and l.patient_id = r.patient_id
                                       and l.appointment_date > asked.appointment_date
                                       and l.status <> 'CANCELLED') as booked,
                             exists (select 1 from appointments l
                                     where l.clinic_id = r.clinic_id and l.patient_id = r.patient_id
                                       and l.appointment_date > asked.appointment_date
                                       and l.status = 'COMPLETED') as returned
                      from patient_recalls r
                      join appointments asked on asked.clinic_id = r.clinic_id and asked.id = r.appointment_id
                      where r.clinic_id = ? and r.follow_up_date between ? and ?
                """);
        List<Object> args = new ArrayList<>(List.of(clinicId, Date.valueOf(from), Date.valueOf(to)));
        if (doctorId != null) {
            sql.append(" and r.doctor_id = ?");
            args.add(doctorId);
        }
        sql.append(") recalls");
        return jdbc.queryForObject(sql.toString(), (rs, n) -> new RecallSummary(
                rs.getInt("due"), rs.getInt("reminded"), rs.getInt("booked"), rs.getInt("completed"),
                rs.getInt("closed_without_visit"), conversionPercent(rs.getInt("completed"), rs.getInt("due"))),
                args.toArray());
    }

    /** Follow-ups that led to a completed visit, as a whole percentage; null when none were due. */
    static Integer conversionPercent(int completed, int due) {
        return due == 0 ? null : (int) Math.round(100.0 * completed / due);
    }

    /** Patients registered in the range, by the clinic's calendar. Not narrowed by doctor. */
    private int countNewPatients(UUID clinicId, LocalDate from, LocalDate to) {
        Integer count = jdbc.queryForObject("""
                select count(*) from patients
                where clinic_id = ? and deleted_at is null and created_at >= ? and created_at < ?
                """, Integer.class, clinicId,
                Timestamp.from(from.atStartOfDay(ClockConfig.CLINIC_ZONE).toInstant()),
                Timestamp.from(to.plusDays(1).atStartOfDay(ClockConfig.CLINIC_ZONE).toInstant()));
        return count == null ? 0 : count;
    }

    public record AppointmentSummary(int total, int completed, int cancelled, int noShow) {
    }

    /**
     * Follow-ups whose date is in the range.
     *
     * @param reminded           a WhatsApp reminder was sent
     * @param booked             the patient made a later appointment that was not cancelled, kept or not
     * @param completed          the patient came back: a later visit was completed
     * @param closedWithoutVisit staff marked it completed and the patient has not been back
     * @param conversionPercent  completed out of due; null when none were due
     */
    public record RecallSummary(int due, int reminded, int booked, int completed, int closedWithoutVisit,
                                Integer conversionPercent) {
    }

    public record RevenueSummary(BigDecimal billed, BigDecimal collected, BigDecimal pending,
                                 Map<Payment.Mode, BigDecimal> collectedByMode) {
    }

    /** {@code billed} and {@code collected} are null for staff who may not see revenue. */
    public record DayRow(LocalDate date, int appointments, int completed, int cancelled, int noShow,
                         BigDecimal billed, BigDecimal collected) {
    }

    /** {@code month} is {@code yyyy-MM}. */
    public record MonthRow(String month, BigDecimal billed, BigDecimal collected) {
    }

    /**
     * @param newPatients    registered in the range, clinic-wide (a doctor filter does not narrow it)
     * @param revenueVisible false for staff who may not see revenue; then {@code revenue} and
     *                       {@code monthly} are null
     * @param monthly        the 12 months ending with the month of {@code to}
     */
    public record ReportResponse(LocalDate from, LocalDate to, UUID doctorId, AppointmentSummary appointments,
                                 int newPatients, RecallSummary recalls, boolean revenueVisible, RevenueSummary revenue,
                                 List<DayRow> daily, List<MonthRow> monthly) {
    }
}
