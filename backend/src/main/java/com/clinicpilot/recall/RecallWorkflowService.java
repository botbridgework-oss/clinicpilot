package com.clinicpilot.recall;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.ConflictException;
import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.recall.RecallWorkflowDtos.ContactChannel;
import com.clinicpilot.recall.RecallWorkflowDtos.ContactOutcome;
import com.clinicpilot.recall.RecallWorkflowDtos.ContactRequest;
import com.clinicpilot.recall.RecallWorkflowDtos.ContactResponse;
import com.clinicpilot.recall.RecallWorkflowDtos.RecallState;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.security.tenant.TenantContext;

/**
 * What the front desk does about a recall: records contacts, snoozes it,
 * marks it completed, or reopens it. Open to all staff of the clinic. The
 * recall's status and its WhatsApp reminder are brought up to date in the
 * same transaction, and every action is written to the audit log.
 */
@Service
public class RecallWorkflowService {

    public static final String RECALL_CLOSED = "RECALL_CLOSED";
    public static final String RECALL_BOOKED = "RECALL_BOOKED";
    public static final String NOTHING_TO_REOPEN = "NOTHING_TO_REOPEN";
    static final int MAX_SNOOZE_DAYS = 180;
    private static final int MAX_CONTACTS_LISTED = 50;

    private final PatientRecallRepository recalls;
    private final RecallService recallService;
    private final RecallStatusService statuses;
    private final AuditLogger audit;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public RecallWorkflowService(PatientRecallRepository recalls, RecallService recallService,
                                 RecallStatusService statuses, AuditLogger audit, JdbcTemplate jdbc, Clock clock) {
        this.recalls = recalls;
        this.recallService = recallService;
        this.statuses = statuses;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** The recall's patient's contact history, newest first, including contacts about earlier recalls. */
    @Transactional(readOnly = true)
    public List<ContactResponse> contacts(UUID recallId) {
        PatientRecall recall = recalls.findById(recallId).orElseThrow(RecallWorkflowService::notFound);
        return jdbc.query("""
                select c.id, c.channel, c.outcome, c.note, c.contacted_at, u.full_name
                from patient_recall_contacts c
                join users u on u.clinic_id = c.clinic_id and u.id = c.contacted_by
                where c.clinic_id = ? and c.patient_id = ?
                order by c.contacted_at desc, c.created_at desc
                limit ?
                """,
                (rs, n) -> new ContactResponse(rs.getObject("id", UUID.class),
                        ContactChannel.valueOf(rs.getString("channel")),
                        ContactOutcome.valueOf(rs.getString("outcome")), rs.getString("note"),
                        rs.getString("full_name"), rs.getTimestamp("contacted_at").toInstant()),
                TenantContext.require(), recall.getPatientId(), MAX_CONTACTS_LISTED);
    }

    /** Records that the patient was contacted. Does not change the recall's status. */
    @Transactional
    public RecallState recordContact(UUID recallId, ContactRequest request, CurrentUser user) {
        PatientRecall recall = lock(recallId);
        jdbc.update("""
                insert into patient_recall_contacts (clinic_id, patient_id, recall_id, channel, outcome, note,
                                                     contacted_by, contacted_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, TenantContext.require(), recall.getPatientId(), recallId, request.channel().name(),
                request.outcome().name(), clean(request.note()), user.userId(), Timestamp.from(clock.instant()));
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("channel", request.channel().name());
        values.put("outcome", request.outcome().name());
        values.put("note", clean(request.note()));
        audit.record(user.userId(), "RECALL_CONTACTED", "PATIENT_RECALL", recallId, null, values);
        return state(recall);
    }

    /** Puts the recall aside: it returns by itself on {@code until}. */
    @Transactional
    public RecallState snooze(UUID recallId, LocalDate until, CurrentUser user) {
        LocalDate today = LocalDate.now(clock);
        if (!until.isAfter(today)) {
            throw new InvalidFieldException("until", "The snooze date must be after today");
        }
        if (until.isAfter(today.plusDays(MAX_SNOOZE_DAYS))) {
            throw new InvalidFieldException("until",
                    "A recall can be snoozed for at most " + MAX_SNOOZE_DAYS + " days");
        }
        PatientRecall recall = lock(recallId);
        requireOpen(recall);
        if ("BOOKED".equals(statuses.statusOf(recallId))) {
            throw new ConflictException(RECALL_BOOKED, "The patient already has an appointment booked.");
        }
        Map<String, Object> before = snapshot(recall);
        recall.snooze(until, user.userId());
        return changed(recall, "RECALL_SNOOZED", before, user);
    }

    /** Marks the recall completed without a visit, for example when the patient was seen elsewhere. */
    @Transactional
    public RecallState complete(UUID recallId, String note, CurrentUser user) {
        PatientRecall recall = lock(recallId);
        requireOpen(recall);
        Map<String, Object> before = snapshot(recall);
        recall.close(clock.instant(), clean(note), user.userId());
        return changed(recall, "RECALL_COMPLETED", before, user);
    }

    /** Undoes a snooze or a completion marked by hand. */
    @Transactional
    public RecallState reopen(UUID recallId, CurrentUser user) {
        PatientRecall recall = lock(recallId);
        if (recall.getClosedAt() == null && recall.getSnoozedUntil() == null) {
            throw new ConflictException(NOTHING_TO_REOPEN, "This recall is not snoozed or marked completed.");
        }
        Map<String, Object> before = snapshot(recall);
        recall.reopen(user.userId());
        return changed(recall, "RECALL_REOPENED", before, user);
    }

    // -- helpers -------------------------------------------------------------

    private RecallState changed(PatientRecall recall, String action, Map<String, Object> before, CurrentUser user) {
        recalls.saveAndFlush(recall);
        audit.record(user.userId(), action, "PATIENT_RECALL", recall.getId(), before, snapshot(recall));
        recallService.patientChanged(recall.getPatientId());
        return state(recall);
    }

    private void requireOpen(PatientRecall recall) {
        // Worked out afresh: a visit may have been completed since the page was loaded.
        statuses.refreshRecall(recall.getId());
        if ("COMPLETED".equals(statuses.statusOf(recall.getId()))) {
            throw new ConflictException(RECALL_CLOSED, "This recall is already completed.");
        }
    }

    private PatientRecall lock(UUID recallId) {
        return recalls.findForUpdate(recallId).orElseThrow(RecallWorkflowService::notFound);
    }

    private RecallState state(PatientRecall recall) {
        return new RecallState(recall.getId(), statuses.statusOf(recall.getId()), recall.getSnoozedUntil(),
                recall.getClosedAt());
    }

    private static Map<String, Object> snapshot(PatientRecall recall) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("snoozedUntil", recall.getSnoozedUntil() == null ? null : recall.getSnoozedUntil().toString());
        values.put("closedAt", recall.getClosedAt() == null ? null : recall.getClosedAt().toString());
        values.put("closedNote", recall.getClosedNote());
        return values;
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static NotFoundException notFound() {
        return new NotFoundException("Recall not found");
    }
}
