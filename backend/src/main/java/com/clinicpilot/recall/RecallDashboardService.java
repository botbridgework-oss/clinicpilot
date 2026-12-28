package com.clinicpilot.recall;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.recall.RecallDashboardDtos.Category;
import com.clinicpilot.recall.RecallDashboardDtos.Dashboard;
import com.clinicpilot.recall.RecallDashboardDtos.FollowUpStatus;
import com.clinicpilot.recall.RecallDashboardDtos.Row;
import com.clinicpilot.recall.RecallDashboardDtos.Summary;
import com.clinicpilot.recall.RecallWorkflowDtos.ContactOutcome;
import com.clinicpilot.security.tenant.TenantContext;

/**
 * Reads the patient recall dashboard: every patient who has been seen at the
 * clinic, with their latest follow-up (if any) and where they stand on it.
 *
 * <p>Read-only. Each patient appears once. Their follow-up is the recall of
 * their most recent visit that asked for one; its status is the one stored
 * on the recall, which {@link RecallJobs} keeps up to date.
 * Every query names the clinic explicitly, as well as relying on row-level
 * security.
 */
@Service
public class RecallDashboardService {

    static final int MAX_PAGE_SIZE = 100;

    /** One row per patient who has a completed visit. Needs :clinic and :today. */
    private static final String PATIENT_ROWS = """
            with last_visits as (
                select distinct on (a.patient_id)
                       a.patient_id, a.appointment_date as last_visit, a.doctor_id
                from appointments a
                where a.clinic_id = :clinic and a.status = 'COMPLETED'
                order by a.patient_id, a.appointment_date desc, a.completed_at desc
            ),
            latest_recalls as (
                select distinct on (r.patient_id)
                       r.id, r.patient_id, r.doctor_id, r.appointment_id, r.follow_up_date, r.instructions,
                       r.reminder_days_before, r.status, r.snoozed_until, r.closed_at
                from patient_recalls r
                join appointments source on source.clinic_id = r.clinic_id and source.id = r.appointment_id
                where r.clinic_id = :clinic
                order by r.patient_id, source.appointment_date desc, r.created_at desc
            ),
            patient_rows as (
                select p.id as patient_id, p.full_name as patient_name, p.patient_code, p.phone,
                       not p.whatsapp_opt_in as do_not_contact,
                       d.id as doctor_id, d.full_name as doctor_name,
                       v.last_visit,
                       r.id as recall_id, r.appointment_id, r.follow_up_date, r.instructions,
                       r.reminder_days_before,
                       coalesce(r.status, 'NO_FOLLOW_UP') as status,
                       m.status as reminder_status, m.scheduled_at as reminder_scheduled_at,
                       m.sent_at as reminder_sent_at,
                       r.snoozed_until, r.closed_at is not null as closed_by_staff,
                       c.contacted_at as last_contact_at, c.outcome as last_contact_outcome,
                       coalesce(c.contact_count, 0) as contact_count
                from patients p
                join last_visits v on v.patient_id = p.id
                left join latest_recalls r on r.patient_id = p.id
                -- The recall's WhatsApp reminder, if one was ever queued: the latest one.
                left join lateral (
                    select n.status, n.scheduled_at, n.sent_at
                    from notifications n
                    where n.clinic_id = p.clinic_id and n.appointment_id = r.appointment_id
                      and n.type = 'FOLLOW_UP'
                    order by n.created_at desc, n.id desc
                    limit 1
                ) m on true
                -- The latest contact staff recorded about this recall, and how many there were.
                left join lateral (
                    select k.contacted_at, k.outcome, count(*) over () as contact_count
                    from patient_recall_contacts k
                    where k.clinic_id = p.clinic_id and k.recall_id = r.id
                    order by k.contacted_at desc, k.created_at desc
                    limit 1
                ) c on true
                join users d on d.clinic_id = p.clinic_id and d.id = coalesce(r.doctor_id, v.doctor_id)
                where p.clinic_id = :clinic and p.deleted_at is null
            ),
            scored as (
                select pr.*,
                       case when pr.status = 'OVERDUE' then (cast(:today as date) - pr.follow_up_date) else 0 end as days_overdue
                from patient_rows pr
            )
            """;

    /** What the table can be sorted by, and the SQL for each. Never built from user text. */
    private static final Map<String, String> SORTS = Map.of(
            "patient", "lower(patient_name)",
            "doctor", "lower(doctor_name)",
            "lastVisit", "last_visit",
            "followUpDate", "follow_up_date",
            "daysOverdue", "days_overdue",
            "status", "status");

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public RecallDashboardService(NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * @param from,to an optional range for the follow-up date; a patient with no follow-up date is
     *                matched on their last visit instead
     * @param category the pill; narrows the table but not the summary
     * @param minDaysOverdue only patients overdue by at least this many days
     */
    @Transactional(readOnly = true)
    public Dashboard dashboard(LocalDate from, LocalDate to, UUID doctorId, String search, Category category,
                               FollowUpStatus status, Integer minDaysOverdue, String sort, String direction,
                               int page, int size) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new InvalidFieldException("to", "The end date must not be before the start date");
        }
        if (page < 0) {
            throw new InvalidFieldException("page", "The page cannot be negative");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidFieldException("size", "The page size must be between 1 and " + MAX_PAGE_SIZE);
        }
        if (minDaysOverdue != null && minDaysOverdue < 0) {
            throw new InvalidFieldException("minDaysOverdue", "Days overdue cannot be negative");
        }
        String sortColumn = SORTS.get(sort == null || sort.isBlank() ? "daysOverdue" : sort);
        if (sortColumn == null) {
            throw new InvalidFieldException("sort", "The table cannot be sorted by that column");
        }
        boolean descending = direction == null || direction.isBlank()
                ? sort == null || sort.isBlank()
                : "desc".equalsIgnoreCase(direction);
        if (direction != null && !direction.isBlank()
                && !"asc".equalsIgnoreCase(direction) && !"desc".equalsIgnoreCase(direction)) {
            throw new InvalidFieldException("direction", "The direction must be asc or desc");
        }

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("clinic", TenantContext.require())
                .addValue("today", Date.valueOf(LocalDate.now(clock)));

        // The scope: what both the summary and the table are limited to.
        List<String> scope = new ArrayList<>();
        if (from != null) {
            scope.add("coalesce(follow_up_date, last_visit) >= cast(:from as date)");
            params.addValue("from", Date.valueOf(from));
        }
        if (to != null) {
            scope.add("coalesce(follow_up_date, last_visit) <= cast(:to as date)");
            params.addValue("to", Date.valueOf(to));
        }
        if (doctorId != null) {
            scope.add("doctor_id = :doctor");
            params.addValue("doctor", doctorId);
        }
        String term = search == null ? "" : search.trim();
        if (!term.isEmpty()) {
            scope.add("""
                    (patient_name ilike :term escape '\\' or patient_code ilike :term escape '\\'
                     or (cast(:digits as text) <> '' and regexp_replace(phone, '[^0-9]', '', 'g') like :digitsLike))
                    """);
            // Only something that looks like a phone number is matched against phones.
            String digits = term.matches("[0-9+()\\-\\s]+") ? term.replaceAll("[^0-9]", "") : "";
            params.addValue("term", "%" + escapeLike(term) + "%");
            params.addValue("digits", digits);
            params.addValue("digitsLike", "%" + digits + "%");
        }
        String scopeSql = where(scope);

        Summary summary = jdbc.queryForObject(PATIENT_ROWS + """
                select count(*) filter (where recall_id is not null)     as with_follow_up,
                       count(*) filter (where recall_id is null)         as without_follow_up_date,
                       count(*) filter (where status = 'OVERDUE')        as overdue,
                       count(*) filter (where status = 'UPCOMING')       as future_follow_ups,
                       count(*) filter (where do_not_contact)            as do_not_contact
                from scored
                """ + scopeSql, params,
                (rs, n) -> new Summary(rs.getLong("with_follow_up"), rs.getLong("without_follow_up_date"),
                        rs.getLong("overdue"), rs.getLong("future_follow_ups"), rs.getLong("do_not_contact")));

        // The table: the scope, narrowed by the pill and the advanced filters.
        List<String> filters = new ArrayList<>(scope);
        switch (category == null ? Category.ALL : category) {
            case ALL -> { }
            case WITH_FOLLOW_UP -> filters.add("recall_id is not null");
            case DO_NOT_CONTACT -> filters.add("do_not_contact");
            case NO_FOLLOW_UP, OVERDUE, DUE_TODAY, UPCOMING, SNOOZED, BOOKED, COMPLETED -> {
                filters.add("status = :category");
                params.addValue("category", category.name());
            }
        }
        if (status != null) {
            filters.add("status = :status");
            params.addValue("status", status.name());
        }
        if (minDaysOverdue != null && minDaysOverdue > 0) {
            filters.add("days_overdue >= :minDaysOverdue");
            params.addValue("minDaysOverdue", minDaysOverdue);
        }
        String filterSql = where(filters);

        long total = jdbc.queryForObject(PATIENT_ROWS + "select count(*) from scored " + filterSql, params,
                Long.class);

        params.addValue("limit", size).addValue("offset", (long) page * size);
        List<Row> rows = jdbc.query(PATIENT_ROWS + "select * from scored " + filterSql
                        + " order by " + sortColumn + (descending ? " desc" : " asc") + " nulls last,"
                        + " lower(patient_name), patient_id limit :limit offset :offset",
                params,
                (rs, n) -> new Row(
                        rs.getObject("patient_id", UUID.class),
                        rs.getString("patient_name"),
                        rs.getString("patient_code"),
                        rs.getString("phone"),
                        rs.getObject("doctor_id", UUID.class),
                        rs.getString("doctor_name"),
                        rs.getObject("last_visit", LocalDate.class),
                        rs.getObject("recall_id", UUID.class),
                        rs.getObject("appointment_id", UUID.class),
                        rs.getObject("follow_up_date", LocalDate.class),
                        rs.getString("instructions"),
                        (Integer) rs.getObject("reminder_days_before"),
                        rs.getInt("days_overdue"),
                        FollowUpStatus.valueOf(rs.getString("status")),
                        rs.getBoolean("do_not_contact"),
                        rs.getString("reminder_status"),
                        instant(rs.getTimestamp("reminder_scheduled_at")),
                        instant(rs.getTimestamp("reminder_sent_at")),
                        rs.getObject("snoozed_until", LocalDate.class),
                        rs.getBoolean("closed_by_staff"),
                        instant(rs.getTimestamp("last_contact_at")),
                        rs.getString("last_contact_outcome") == null
                                ? null : ContactOutcome.valueOf(rs.getString("last_contact_outcome")),
                        rs.getInt("contact_count")));

        int totalPages = (int) Math.ceil((double) total / size);
        return new Dashboard(summary, rows, page, size, total, totalPages);
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static String where(List<String> conditions) {
        return conditions.isEmpty() ? "" : " where " + String.join(" and ", conditions);
    }

    private static String escapeLike(String term) {
        return term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
