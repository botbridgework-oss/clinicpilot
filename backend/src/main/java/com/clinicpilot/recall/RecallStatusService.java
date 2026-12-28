package com.clinicpilot.recall;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.security.tenant.TenantContext;

/**
 * Keeps the stored status of the current clinic's recalls in step with the
 * calendar and with the patients' appointments: upcoming, due today, overdue,
 * snoozed, booked, or completed. The rule itself lives in the database function
 * {@code patient_recall_status}, so there is one definition of it.
 *
 * <p>Only rows whose status actually changes are written. Sends nothing.
 */
@Service
public class RecallStatusService {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public RecallStatusService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Brings every recall of the current clinic up to date. Returns how many changed. */
    @Transactional
    public int refreshClinic() {
        return jdbc.update("""
                update patient_recalls r
                set status = patient_recall_status(r, ?), status_changed_at = now()
                where r.clinic_id = ? and r.status <> patient_recall_status(r, ?)
                """, today(), TenantContext.require(), today());
    }

    /** Brings one recall up to date straight away, for example just after it was saved. */
    @Transactional
    public void refreshRecall(UUID recallId) {
        jdbc.update("""
                update patient_recalls r
                set status = patient_recall_status(r, ?), status_changed_at = now()
                where r.clinic_id = ? and r.id = ? and r.status <> patient_recall_status(r, ?)
                """, today(), TenantContext.require(), recallId, today());
    }

    /** Brings one patient's recalls up to date straight away, for example when they book. */
    @Transactional
    public void refreshPatient(UUID patientId) {
        jdbc.update("""
                update patient_recalls r
                set status = patient_recall_status(r, ?), status_changed_at = now()
                where r.clinic_id = ? and r.patient_id = ? and r.status <> patient_recall_status(r, ?)
                """, today(), TenantContext.require(), patientId, today());
    }

    /** The recall's stored status. */
    @Transactional(readOnly = true)
    public String statusOf(UUID recallId) {
        return jdbc.queryForObject("select status from patient_recalls where clinic_id = ? and id = ?",
                String.class, TenantContext.require(), recallId);
    }

    /** True if the recall is upcoming or due today, going by its stored status. */
    @Transactional(readOnly = true)
    public boolean isStillExpected(UUID recallId) {
        Boolean expected = jdbc.queryForObject("""
                select exists (select 1 from patient_recalls
                               where clinic_id = ? and id = ? and status in ('UPCOMING', 'DUE_TODAY'))
                """, Boolean.class, TenantContext.require(), recallId);
        return Boolean.TRUE.equals(expected);
    }

    private Date today() {
        return Date.valueOf(LocalDate.now(clock));
    }
}
