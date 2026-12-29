package com.clinicpilot.treatmentcheck;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.notification.provider.WhatsAppProvider;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.security.tenant.TenantContext;

/** The patient's answer on their private page, and what staff see of the answers. */
@Service
public class TreatmentCheckService {

    /** How long after the question the page still takes an answer. */
    static final int OPEN_DAYS = 30;
    static final Duration COUNTED = Duration.ofDays(30);
    private static final int MAX_ROWS = 50;

    public enum Answer {
        BETTER, SAME, WORSE
    }

    /**
     * What the private link shows. Never the patient, the illness or a medicine.
     *
     * @param bookingToken the clinic's booking link, or null if online booking is off
     */
    public record PatientView(String clinicName, String clinicPhone, Answer answer, boolean open,
                              String bookingToken) {
    }

    public record AttentionRow(UUID id, UUID patientId, String patientName, String phone, String doctorName,
                               LocalDate visitDate, Answer answer, Instant answeredAt) {
    }

    /** Questions sent in the last 30 days and the answers to them. */
    public record Counts(int asked, int better, int same, int worse) {
    }

    /** @param attention patients who feel the same or worse and nobody has followed up yet, worse first */
    public record DeskView(boolean enabled, boolean whatsappEnabled, Counts counts, List<AttentionRow> attention) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final WhatsAppProvider provider;
    private final AuditLogger audit;
    private final Clock clock;

    public TreatmentCheckService(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                                 WhatsAppProvider provider, AuditLogger audit, Clock clock) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.provider = provider;
        this.audit = audit;
        this.clock = clock;
    }

    // -- the patient's private link -------------------------------------------

    public PatientView view(String token) {
        String hash = TreatmentCheckPlanner.hash(token);
        return inClinic(hash, () -> viewHere(hash));
    }

    /** The first answer stands; answering again changes nothing. */
    public PatientView answer(String token, Answer answer) {
        String hash = TreatmentCheckPlanner.hash(token);
        return inClinic(hash, () -> {
            jdbc.queryForList("""
                    update treatment_checks set answer = ?, answered_at = ?
                    where clinic_id = ? and token_hash = ? and answer is null and ask_on >= ?
                    returning id
                    """, UUID.class, answer.name(), Timestamp.from(clock.instant()), TenantContext.require(), hash,
                    Date.valueOf(LocalDate.now(clock).minusDays(OPEN_DAYS)))
                    .forEach(id -> audit.record(null, "TREATMENT_CHECK_ANSWERED", "TREATMENT_CHECK", id, null,
                            Map.of("answer", answer.name())));
            return viewHere(hash);
        });
    }

    private PatientView viewHere(String hash) {
        LocalDate oldest = LocalDate.now(clock).minusDays(OPEN_DAYS);
        return jdbc.query("""
                        select c.name, c.phone, t.answer, t.ask_on,
                               case when s.enabled then c.self_registration_token end as booking_token
                        from treatment_checks t
                        join clinics c on c.id = t.clinic_id
                        left join booking_settings s on s.clinic_id = t.clinic_id
                        where t.clinic_id = ? and t.token_hash = ?
                        """,
                        (rs, n) -> {
                            String answer = rs.getString("answer");
                            return new PatientView(rs.getString("name"), rs.getString("phone"),
                                    answer == null ? null : Answer.valueOf(answer),
                                    answer == null && !rs.getDate("ask_on").toLocalDate().isBefore(oldest),
                                    rs.getString("booking_token"));
                        }, TenantContext.require(), hash)
                .stream().findFirst().orElseThrow(TreatmentCheckService::noSuchLink);
    }

    private <T> T inClinic(String hash, Supplier<T> work) {
        UUID clinicId = jdbc.queryForList("select * from treatment_check_find_clinic(?)", UUID.class, hash)
                .stream().findFirst().orElseThrow(TreatmentCheckService::noSuchLink);
        return TenantContext.callAs(clinicId, () -> transactions.execute(status -> work.get()));
    }

    private static NotFoundException noSuchLink() {
        return new NotFoundException("This link is not valid. Please call the clinic.");
    }

    // -- staff ----------------------------------------------------------------

    @Transactional(readOnly = true)
    public DeskView desk() {
        UUID clinicId = TenantContext.require();
        boolean enabled = isEnabled();
        Counts counts = jdbc.queryForObject("""
                select count(*), count(*) filter (where t.answer = 'BETTER'),
                       count(*) filter (where t.answer = 'SAME'), count(*) filter (where t.answer = 'WORSE')
                from treatment_checks t
                join notifications n on n.clinic_id = t.clinic_id and n.appointment_id = t.appointment_id
                                    and n.type = 'TREATMENT_CHECK' and n.status in ('SENT', 'DELIVERED', 'READ')
                where t.clinic_id = ? and n.sent_at >= ?
                """, (rs, n) -> new Counts(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)),
                clinicId, Timestamp.from(clock.instant().minus(COUNTED)));
        List<AttentionRow> attention = jdbc.query("""
                select t.id, p.id as patient_id, p.full_name, p.phone, d.full_name as doctor_name,
                       a.appointment_date, t.answer, t.answered_at
                from treatment_checks t
                join appointments a on a.clinic_id = t.clinic_id and a.id = t.appointment_id
                join patients p on p.clinic_id = t.clinic_id and p.id = t.patient_id
                join users d on d.clinic_id = t.clinic_id and d.id = t.doctor_id
                where t.clinic_id = ? and t.answer in ('SAME', 'WORSE') and t.handled_at is null
                  and p.deleted_at is null
                order by (t.answer = 'WORSE') desc, t.answered_at, t.id
                limit ?
                """,
                (rs, n) -> new AttentionRow(rs.getObject("id", UUID.class), rs.getObject("patient_id", UUID.class),
                        rs.getString("full_name"), rs.getString("phone"), rs.getString("doctor_name"),
                        rs.getDate("appointment_date").toLocalDate(), Answer.valueOf(rs.getString("answer")),
                        rs.getTimestamp("answered_at").toInstant()),
                clinicId, MAX_ROWS);
        return new DeskView(enabled, provider.isEnabled(), counts, attention);
    }

    /** Someone has spoken to the patient: takes them off the list. */
    @Transactional
    public void handled(UUID id, CurrentUser user) {
        int changed = jdbc.update("""
                update treatment_checks set handled_by = ?, handled_at = ?
                where clinic_id = ? and id = ? and answer is not null and handled_at is null
                """, user.userId(), Timestamp.from(clock.instant()), TenantContext.require(), id);
        if (changed == 1) {
            audit.record(user.userId(), "TREATMENT_CHECK_HANDLED", "TREATMENT_CHECK", id, null,
                    Map.of("handled", true));
        } else if (jdbc.queryForList("select id from treatment_checks where clinic_id = ? and id = ? "
                + "and handled_at is not null", TenantContext.require(), id).isEmpty()) {
            throw new NotFoundException("Answer not found");
        }
    }

    /** Switching off also withdraws the questions that have not gone out. */
    @Transactional
    public void switchTo(boolean enabled, CurrentUser user) {
        if (!(user.isDoctor() && user.owner())) {
            throw new AccessDeniedException("Only the clinic owner can switch the treatment check on or off");
        }
        UUID clinicId = TenantContext.require();
        if (isEnabled() == enabled) {
            return;
        }
        jdbc.update("update clinics set treatment_checks_enabled = ? where id = ?", enabled, clinicId);
        if (!enabled) {
            jdbc.update("""
                    update notifications
                    set status = 'CANCELLED', error_message = 'The treatment check was switched off',
                        version = version + 1
                    where clinic_id = ? and type = 'TREATMENT_CHECK' and status = 'PENDING'
                    """, clinicId);
        }
        audit.record(user.userId(), "TREATMENT_CHECK_SETTING_CHANGED", "CLINIC", clinicId,
                Map.of("enabled", !enabled), Map.of("enabled", enabled));
    }

    private boolean isEnabled() {
        return Boolean.TRUE.equals(jdbc.queryForObject("select treatment_checks_enabled from clinics where id = ?",
                Boolean.class, TenantContext.require()));
    }
}
