package com.clinicpilot.notification;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.appointment.Appointment;
import com.clinicpilot.appointment.AppointmentType;
import com.clinicpilot.config.ClinicPilotProperties;
import com.clinicpilot.config.ClockConfig;
import com.clinicpilot.notification.provider.WhatsAppProvider;
import com.clinicpilot.patient.Patient;
import com.clinicpilot.security.tenant.TenantContext;

/**
 * Decides which messages an appointment gets and queues them. Called by the
 * appointment service inside its transaction, so a booking and its messages
 * are saved together or not at all.
 *
 * <p>Nothing is queued when WhatsApp is disabled, or for a patient who has
 * not agreed to messages. Consent is checked again when each message is sent.
 */
@Service
public class ReminderPlanner {

    private static final List<NotificationType> APPOINTMENT_MESSAGES =
            List.of(NotificationType.APPOINTMENT_CONFIRMATION, NotificationType.APPOINTMENT_REMINDER);

    private final NotificationRepository notifications;
    private final MessageTemplates templates;
    private final WhatsAppProvider provider;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ClinicPilotProperties.WhatsApp settings;

    public ReminderPlanner(NotificationRepository notifications, MessageTemplates templates,
                           WhatsAppProvider provider, JdbcTemplate jdbc, Clock clock,
                           ClinicPilotProperties properties) {
        this.notifications = notifications;
        this.templates = templates;
        this.provider = provider;
        this.jdbc = jdbc;
        this.clock = clock;
        this.settings = properties.whatsapp();
    }

    /**
     * A time was booked: confirm it now, and remind the patient ahead of it.
     * Walk-ins get neither; they are already at the clinic.
     */
    @Transactional
    public void appointmentBooked(Appointment appointment) {
        if (!shouldMessage(appointment.getPatient()) || appointment.getType() != AppointmentType.SCHEDULED) {
            return;
        }
        Patient patient = appointment.getPatient();
        Clinic clinic = clinic();
        Instant now = clock.instant();
        Instant start = appointment.getAppointmentDate().atTime(appointment.getSlotTime())
                .atZone(ClockConfig.CLINIC_ZONE).toInstant();

        queue(patient, appointment.getId(), NotificationType.APPOINTMENT_CONFIRMATION,
                templates.appointmentConfirmation(patient.getFullName(), clinic.name(),
                        appointment.getAppointmentDate(), appointment.getSlotTime()),
                now);

        // Booked inside the reminder window (say, this evening for tomorrow
        // morning): the confirmation that just went out is reminder enough.
        Instant remindAt = start.minus(settings.reminderLead());
        if (remindAt.isAfter(now)) {
            queue(patient, appointment.getId(), NotificationType.APPOINTMENT_REMINDER,
                    templates.appointmentReminder(patient.getFullName(), clinic.name(),
                            appointment.getAppointmentDate(), appointment.getSlotTime()),
                    remindAt);
        }
    }

    /** The appointment was cancelled or marked no-show: drop its messages that have not gone out. */
    @Transactional
    public void appointmentClosed(UUID appointmentId) {
        notifications.cancelPending(appointmentId, APPOINTMENT_MESSAGES, "The appointment was cancelled");
    }

    /** The day-before reminder; see {@link #followUpSet(Appointment, LocalDate, int)}. */
    @Transactional
    public boolean followUpSet(Appointment appointment, LocalDate followUpDate) {
        return followUpSet(appointment, followUpDate, 1);
    }

    /**
     * The doctor asked the patient to come back on {@code followUpDate}:
     * remind them {@code reminderDaysBefore} days ahead (0 is the day
     * itself), at the configured time of day.
     *
     * @return true if a message was queued; false if WhatsApp is off, the
     *         patient has not agreed to messages, the send time has already
     *         passed, or the visit already has a live follow-up message
     */
    @Transactional
    public boolean followUpSet(Appointment appointment, LocalDate followUpDate, int reminderDaysBefore) {
        if (!shouldMessage(appointment.getPatient())) {
            return false;
        }
        Instant sendAt = followUpDate.minusDays(reminderDaysBefore).atTime(settings.followUpSendTime())
                .atZone(ClockConfig.CLINIC_ZONE).toInstant();
        if (!sendAt.isAfter(clock.instant())) {
            // The send time has passed: the patient has just been told in person.
            return false;
        }
        if (notifications.existsLive(appointment.getId(), NotificationType.FOLLOW_UP)) {
            return false;
        }
        Patient patient = appointment.getPatient();
        Clinic clinic = clinic();
        queue(patient, appointment.getId(), NotificationType.FOLLOW_UP,
                templates.followUp(patient.getFullName(), clinic.name(), followUpDate, clinic.phone()),
                sendAt);
        return true;
    }

    /**
     * The follow-up of a visit was moved, its reminder timing changed, or it
     * was withdrawn: the message waiting to go out must not be sent as it
     * is. A new one is queued on the same terms as {@link #followUpSet}.
     *
     * @param followUpDate the new date, or null if the follow-up was withdrawn
     */
    @Transactional
    public void followUpChanged(Appointment appointment, LocalDate followUpDate, int reminderDaysBefore) {
        // Plain SQL on purpose: it leaves everything the caller has loaded attached.
        jdbc.update("""
                update notifications
                set status = 'CANCELLED', error_message = 'The follow-up was changed', version = version + 1
                where clinic_id = ? and appointment_id = ? and type = 'FOLLOW_UP' and status = 'PENDING'
                """, TenantContext.require(), appointment.getId());
        if (followUpDate != null) {
            followUpSet(appointment, followUpDate, reminderDaysBefore);
        }
    }

    /**
     * Asks the patient on {@code askOn} how they feel after their treatment.
     *
     * @return true if a message was queued; false on the same terms as {@link #followUpSet}
     */
    @Transactional
    public boolean treatmentCheck(Appointment appointment, LocalDate askOn, String linkToken) {
        Patient patient = appointment.getPatient();
        Instant sendAt = askOn.atTime(settings.followUpSendTime()).atZone(ClockConfig.CLINIC_ZONE).toInstant();
        if (!shouldMessage(patient) || !sendAt.isAfter(clock.instant())
                || notifications.existsLive(appointment.getId(), NotificationType.TREATMENT_CHECK)) {
            return false;
        }
        queue(patient, appointment.getId(), NotificationType.TREATMENT_CHECK,
                templates.treatmentCheck(patient.getFullName(), clinic().name(), linkToken), sendAt);
        return true;
    }

    private boolean shouldMessage(Patient patient) {
        return provider.isEnabled() && patient.isWhatsappOptIn();
    }

    private void queue(Patient patient, UUID appointmentId, NotificationType type,
                       MessageTemplates.Message message, Instant sendAt) {
        // One live message of each type per appointment; the database enforces it too.
        if (notifications.existsLive(appointmentId, type)) {
            return;
        }
        notifications.save(new Notification(patient, appointmentId, type, message, sendAt));
    }

    private Clinic clinic() {
        return jdbc.queryForObject("select name, phone from clinics where id = ?",
                (rs, n) -> new Clinic(rs.getString("name"), rs.getString("phone")), TenantContext.require());
    }

    private record Clinic(String name, String phone) {
    }
}
