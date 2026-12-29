package com.clinicpilot.recall;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.appointment.Appointment;
import com.clinicpilot.appointment.AppointmentRepository;
import com.clinicpilot.appointment.AppointmentStatus;
import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.ConflictException;
import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.notification.ReminderPlanner;
import com.clinicpilot.recall.RecallDtos.FollowUpDetails;
import com.clinicpilot.recall.RecallDtos.FollowUpRequest;
import com.clinicpilot.recall.RecallDtos.FollowUpResponse;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.treatmentcheck.TreatmentCheckPlanner;

/**
 * Records the follow-up a doctor asks for when a consultation ends, as a
 * patient recall. A consultation has at most one: saving again changes it,
 * and withdrawing the follow-up removes it.
 *
 * <p>This only records what was asked. Nothing here schedules or sends a
 * recall message.
 */
@Service
public class RecallService {

    public static final String VISIT_NOT_COMPLETED = "VISIT_NOT_COMPLETED";
    static final int MAX_FOLLOW_UP_DAYS = 365;

    private final PatientRecallRepository recalls;
    private final AppointmentRepository appointments;
    private final ReminderPlanner reminders;
    private final RecallStatusService statuses;
    private final RecallReminderService recallReminders;
    private final TreatmentCheckPlanner treatmentChecks;
    private final AuditLogger audit;
    private final Clock clock;

    public RecallService(PatientRecallRepository recalls, AppointmentRepository appointments,
                         ReminderPlanner reminders, RecallStatusService statuses,
                         RecallReminderService recallReminders, TreatmentCheckPlanner treatmentChecks,
                         AuditLogger audit, Clock clock) {
        this.recalls = recalls;
        this.appointments = appointments;
        this.reminders = reminders;
        this.statuses = statuses;
        this.recallReminders = recallReminders;
        this.treatmentChecks = treatmentChecks;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * A consultation has just been completed. Creates its recall if a
     * follow-up was asked for; does nothing otherwise. Must be called inside
     * the completing transaction, which holds the lock on the visit, so two
     * completions cannot both create one.
     */
    @Transactional
    public void consultationCompleted(Appointment visit, FollowUpDetails details, CurrentUser user) {
        if (details == null || details.followUpDate() == null) {
            return;
        }
        requireValidReminder(details.reminderDaysBefore());
        save(visit, details.followUpDate(), clean(details.instructions()), details.reminderDaysOrDefault(), user);
    }

    /**
     * Something that decides where a patient stands has changed: they booked,
     * cancelled, missed or completed an appointment, or staff acted on a
     * recall. Brings their recalls and WhatsApp reminders up to date in the
     * caller's transaction, rather than leaving it to the next job run.
     * Changes made through JPA must have been flushed.
     */
    @Transactional
    public void patientChanged(UUID patientId) {
        statuses.refreshPatient(patientId);
        recallReminders.syncPatient(patientId);
        treatmentChecks.patientChanged(patientId);
    }

    /** The follow-up of a visit, or {@code required: false} when it has none. */
    @Transactional(readOnly = true)
    public FollowUpResponse get(UUID appointmentId, CurrentUser user) {
        Appointment visit = appointments.findById(appointmentId).orElseThrow(RecallService::visitNotFound);
        return toResponse(visit, recalls.findByAppointmentId(appointmentId).orElse(null), user);
    }

    /**
     * Sets, changes or withdraws the follow-up of a completed visit. For
     * doctors only. The visit's own follow-up date is kept in step.
     */
    @Transactional
    public FollowUpResponse update(UUID appointmentId, FollowUpRequest request, CurrentUser user) {
        if (!user.isDoctor()) {
            throw new AccessDeniedException("Only a doctor can change a follow-up");
        }
        Appointment visit = appointments.findForUpdate(appointmentId).orElseThrow(RecallService::visitNotFound);
        if (visit.getStatus() != AppointmentStatus.COMPLETED) {
            throw new ConflictException(VISIT_NOT_COMPLETED,
                    "A follow-up can be changed once the visit has been completed.");
        }
        PatientRecall recall;

        if (Boolean.TRUE.equals(request.required())) {
            if (request.followUpDate() == null) {
                throw new InvalidFieldException("followUpDate", "Choose the follow-up date");
            }
            requireValidDate(request.followUpDate(), visit);
            requireValidReminder(request.reminderDaysBefore());
            int reminderDays = request.reminderDaysBefore() == null
                    ? RecallDtos.DEFAULT_REMINDER_DAYS : request.reminderDaysBefore();
            recall = save(visit, request.followUpDate(), clean(request.instructions()), reminderDays, user);
            visit.changeFollowUp(request.followUpDate());
        } else {
            recalls.findByAppointmentId(appointmentId).ifPresent(existing -> {
                recalls.delete(existing);
                recalls.flush();
                audit.record(user.userId(), "RECALL_REMOVED", "PATIENT_RECALL", existing.getId(),
                        snapshot(existing), null);
            });
            recall = null;
            visit.changeFollowUp(null);
            // The reminder waiting to go out, if any, is withdrawn with the follow-up.
            reminders.followUpChanged(visit, null, 0);
        }
        appointments.saveAndFlush(visit);
        return toResponse(visit, recall, user);
    }

    /** Creates the visit's recall, or changes the one it already has. */
    private PatientRecall save(Appointment visit, LocalDate followUpDate, String instructions, int reminderDays,
                               CurrentUser user) {
        Optional<PatientRecall> existing = recalls.findByAppointmentId(visit.getId());
        if (existing.isPresent()) {
            PatientRecall recall = existing.get();
            Map<String, Object> before = snapshot(recall);
            boolean retimed = !followUpDate.equals(recall.getFollowUpDate())
                    || reminderDays != recall.getReminderDaysBefore();
            recall.change(followUpDate, instructions, reminderDays, user.userId());
            recalls.saveAndFlush(recall);
            Map<String, Object> after = snapshot(recall);
            if (!before.equals(after)) {
                audit.record(user.userId(), "RECALL_UPDATED", "PATIENT_RECALL", recall.getId(), before, after);
            }
            // A moved date can change where the patient stands; do not wait for the job.
            statuses.refreshRecall(recall.getId());
            if (retimed) {
                // The reminder for the old date or timing must not go out.
                reminders.followUpChanged(visit, stillExpected(recall) ? followUpDate : null, reminderDays);
            }
            return recall;
        }
        PatientRecall recall = recalls.saveAndFlush(new PatientRecall(visit.getPatient().getId(),
                visit.getDoctor().getId(), visit.getId(), followUpDate, instructions, reminderDays, user.userId()));
        audit.record(user.userId(), "RECALL_CREATED", "PATIENT_RECALL", recall.getId(), null, snapshot(recall));
        statuses.refreshRecall(recall.getId());
        if (stillExpected(recall)) {
            reminders.followUpSet(visit, followUpDate, reminderDays);
        }
        return recall;
    }

    /** True while the patient has neither booked nor come back: only then is a reminder wanted. */
    private boolean stillExpected(PatientRecall recall) {
        return statuses.isStillExpected(recall.getId());
    }

    private void requireValidDate(LocalDate followUpDate, Appointment visit) {
        LocalDate today = LocalDate.now(clock);
        if (!followUpDate.isAfter(today) || !followUpDate.isAfter(visit.getAppointmentDate())) {
            throw new InvalidFieldException("followUpDate", "The follow-up date must be after today");
        }
        if (followUpDate.isAfter(today.plusDays(MAX_FOLLOW_UP_DAYS))) {
            throw new InvalidFieldException("followUpDate", "The follow-up date can be at most a year ahead");
        }
    }

    private static void requireValidReminder(Integer reminderDaysBefore) {
        if (reminderDaysBefore != null && (reminderDaysBefore < 0 || reminderDaysBefore > 2)) {
            throw new InvalidFieldException("reminderDaysBefore", "Choose when to remind the patient");
        }
    }

    private static FollowUpResponse toResponse(Appointment visit, PatientRecall recall, CurrentUser user) {
        boolean canEdit = user.isDoctor() && visit.getStatus() == AppointmentStatus.COMPLETED;
        if (recall == null) {
            return new FollowUpResponse(visit.getId(), false, null, null, null, null, null, null, canEdit);
        }
        return new FollowUpResponse(visit.getId(), true, recall.getId(), recall.getFollowUpDate(),
                recall.getInstructions(), recall.getReminderDaysBefore(), recall.getCreatedAt(),
                recall.getUpdatedAt(), canEdit);
    }

    private static Map<String, Object> snapshot(PatientRecall recall) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("appointmentId", recall.getAppointmentId().toString());
        values.put("followUpDate", recall.getFollowUpDate().toString());
        values.put("instructions", recall.getInstructions());
        values.put("reminderDaysBefore", recall.getReminderDaysBefore());
        return values;
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static NotFoundException visitNotFound() {
        return new NotFoundException("Appointment not found");
    }
}
