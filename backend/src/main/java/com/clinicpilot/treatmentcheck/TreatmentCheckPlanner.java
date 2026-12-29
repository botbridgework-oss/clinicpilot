package com.clinicpilot.treatmentcheck;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Date;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Collection;
import java.util.HexFormat;
import java.util.OptionalInt;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.appointment.Appointment;
import com.clinicpilot.notification.ReminderPlanner;
import com.clinicpilot.security.tenant.TenantContext;

/**
 * Decides whether a patient is asked how they feel after their treatment, and
 * when. The message itself is queued and sent like every other reminder.
 */
@Service
public class TreatmentCheckPlanner {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final ReminderPlanner reminders;

    public TreatmentCheckPlanner(JdbcTemplate jdbc, ReminderPlanner reminders) {
        this.jdbc = jdbc;
        this.reminders = reminders;
    }

    /**
     * A prescription was signed: ask the day after its short course ends.
     * Nobody is asked when the clinic has not switched the check on, no
     * medicine has a short course, or the patient is due back by then.
     *
     * @param durations    each medicine's duration, as typed
     * @param followUpDate the date the doctor asked them to return, or null
     */
    @Transactional
    public void prescriptionSigned(Appointment visit, LocalDate signedOn, Collection<String> durations,
                                   LocalDate followUpDate) {
        UUID clinicId = TenantContext.require();
        OptionalInt days = TreatmentCourse.days(durations);
        if (days.isEmpty() || !Boolean.TRUE.equals(jdbc.queryForObject(
                "select treatment_checks_enabled from clinics where id = ?", Boolean.class, clinicId))) {
            return;
        }
        LocalDate askOn = signedOn.plusDays(days.getAsInt());
        UUID patientId = visit.getPatient().getId();
        boolean dueBack = followUpDate != null && !followUpDate.isAfter(askOn.plusDays(1));
        if (dueBack || Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from appointments
                               where clinic_id = ? and patient_id = ? and status not in ('CANCELLED', 'NO_SHOW')
                                 and appointment_date > ? and appointment_date <= ?)
                """, Boolean.class, clinicId, patientId, Date.valueOf(visit.getAppointmentDate()),
                Date.valueOf(askOn.plusDays(1))))) {
            return;
        }
        String token = newToken();
        if (reminders.treatmentCheck(visit, askOn, token)) {
            jdbc.update("""
                    insert into treatment_checks (clinic_id, appointment_id, patient_id, doctor_id, ask_on, token_hash)
                    values (?, ?, ?, ?, ?, ?)
                    """, clinicId, visit.getId(), patientId, visit.getDoctor().getId(), Date.valueOf(askOn),
                    hash(token));
        }
    }

    /** The patient booked or came back: a question not yet sent is withdrawn if a doctor sees them by then. */
    @Transactional
    public void patientChanged(UUID patientId) {
        jdbc.update("""
                update notifications n
                set status = 'CANCELLED', error_message = 'No longer needed: the patient is seeing the doctor again',
                    version = n.version + 1
                from treatment_checks t
                join appointments visit on visit.clinic_id = t.clinic_id and visit.id = t.appointment_id
                where t.clinic_id = n.clinic_id and t.appointment_id = n.appointment_id
                  and n.clinic_id = ? and n.type = 'TREATMENT_CHECK' and n.status = 'PENDING' and t.patient_id = ?
                  and exists (select 1 from appointments later
                              where later.clinic_id = t.clinic_id and later.patient_id = t.patient_id
                                and later.status not in ('CANCELLED', 'NO_SHOW')
                                and later.appointment_date > visit.appointment_date
                                and later.appointment_date <= t.ask_on + 1)
                """, TenantContext.require(), patientId);
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
