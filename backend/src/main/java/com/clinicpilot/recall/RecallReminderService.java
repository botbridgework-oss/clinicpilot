package com.clinicpilot.recall;

import java.sql.Time;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.appointment.Appointment;
import com.clinicpilot.appointment.AppointmentRepository;
import com.clinicpilot.config.ClinicPilotProperties;
import com.clinicpilot.config.ClockConfig;
import com.clinicpilot.notification.ReminderPlanner;
import com.clinicpilot.security.tenant.TenantContext;

/**
 * Keeps the current clinic's WhatsApp recall reminders in step with its
 * recalls. A reminder is an ordinary follow-up message in the existing
 * notification queue, so sending, retries, the consent check at send time,
 * delivery reports and the message history are all the existing ones.
 *
 * <p>This service only decides which reminders should exist:
 * <ul>
 *   <li>a patient who is still expected (upcoming or due today), has agreed
 *       to WhatsApp messages and has no reminder gets one, timed the chosen
 *       number of days before the follow-up;</li>
 *   <li>a reminder still waiting for a patient who has since booked or come
 *       back, or whose recall staff snoozed or completed, is withdrawn.</li>
 * </ul>
 * There is never more than one live reminder per recall; the queue's own
 * unique index enforces that as well.
 */
@Service
public class RecallReminderService {

    static final String NO_LONGER_NEEDED = "No longer needed: the patient has booked or come back, or the recall was snoozed or completed";

    private final ReminderPlanner reminders;
    private final AppointmentRepository appointments;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ClinicPilotProperties.WhatsApp settings;

    public RecallReminderService(ReminderPlanner reminders, AppointmentRepository appointments, JdbcTemplate jdbc,
                                 Clock clock, ClinicPilotProperties properties) {
        this.reminders = reminders;
        this.appointments = appointments;
        this.jdbc = jdbc;
        this.clock = clock;
        this.settings = properties.whatsapp();
    }

    /** What one pass did. */
    public record Result(int queued, int withdrawn) {

        public Result plus(Result other) {
            return new Result(queued + other.queued, withdrawn + other.withdrawn);
        }
    }

    /** One pass over the current clinic. */
    @Transactional
    public Result syncClinic() {
        return sync(null);
    }

    /** The same for one patient, straight after something about their recalls changed. */
    @Transactional
    public Result syncPatient(UUID patientId) {
        return sync(patientId);
    }

    /** @param patientId null for every patient of the clinic */
    private Result sync(UUID patientId) {
        UUID clinic = TenantContext.require();

        int withdrawn = jdbc.update("""
                update notifications n
                set status = 'CANCELLED', error_message = ?, version = n.version + 1
                from patient_recalls r
                where r.clinic_id = n.clinic_id and r.appointment_id = n.appointment_id
                  and n.clinic_id = ? and n.type = 'FOLLOW_UP' and n.status = 'PENDING'
                  and r.status in ('BOOKED', 'COMPLETED', 'SNOOZED')
                  and (?::uuid is null or r.patient_id = ?::uuid)
                """, NO_LONGER_NEEDED, clinic, patientId, patientId);

        List<Missing> missing = jdbc.query("""
                select r.appointment_id, r.follow_up_date, r.reminder_days_before
                from patient_recalls r
                join patients p on p.clinic_id = r.clinic_id and p.id = r.patient_id
                where r.clinic_id = ?
                  and (?::uuid is null or r.patient_id = ?::uuid)
                  and r.status in ('UPCOMING', 'DUE_TODAY')
                  and p.whatsapp_opt_in and p.deleted_at is null
                  and patient_recall_reminder_at(r, ?, ?) > ?
                  and not exists (select 1 from notifications n
                                  where n.clinic_id = r.clinic_id and n.appointment_id = r.appointment_id
                                    and n.type = 'FOLLOW_UP' and n.status <> 'CANCELLED')
                order by r.follow_up_date, r.id
                """,
                (rs, n) -> new Missing(rs.getObject("appointment_id", UUID.class),
                        rs.getObject("follow_up_date", LocalDate.class), rs.getInt("reminder_days_before")),
                clinic, patientId, patientId, Time.valueOf(settings.followUpSendTime()), ClockConfig.CLINIC_ZONE.getId(),
                Timestamp.from(clock.instant()));

        int queued = 0;
        for (Missing recall : missing) {
            Appointment visit = appointments.findWithDetails(recall.appointmentId()).orElse(null);
            if (visit != null && reminders.followUpSet(visit, recall.followUpDate(), recall.reminderDaysBefore())) {
                queued++;
            }
        }
        return new Result(queued, withdrawn);
    }

    private record Missing(UUID appointmentId, LocalDate followUpDate, int reminderDaysBefore) {
    }
}
