package com.clinicpilot.appointment;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.appointment.AppointmentDtos.AppointmentResponse;
import com.clinicpilot.appointment.AppointmentDtos.BookAppointmentRequest;
import com.clinicpilot.appointment.AppointmentDtos.Slot;
import com.clinicpilot.appointment.AppointmentDtos.SlotsResponse;
import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.ConflictException;
import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.notification.ReminderPlanner;
import com.clinicpilot.recall.RecallDtos.FollowUpDetails;
import com.clinicpilot.recall.RecallService;
import com.clinicpilot.patient.Patient;
import com.clinicpilot.patient.PatientRepository;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.security.tenant.TenantContext;
import com.clinicpilot.staff.DoctorService;
import com.clinicpilot.staff.SlotGrid;
import com.clinicpilot.staff.StaffUser;

import jakarta.persistence.criteria.Predicate;

@Service
public class AppointmentService {

    public static final String SLOT_TAKEN = "SLOT_TAKEN";
    public static final String DUPLICATE_APPOINTMENT = "DUPLICATE_APPOINTMENT";
    public static final String INVALID_STATUS = "INVALID_STATUS";
    public static final String NOT_TODAY = "NOT_TODAY";

    static final int MAX_DAYS_AHEAD = 90;
    static final int MAX_RANGE_DAYS = 31;
    static final int MAX_FOLLOW_UP_DAYS = 365;
    private static final String LIVE_SLOT_INDEX = "appointments_live_slot_key";

    private final AppointmentRepository appointments;
    private final PatientRepository patients;
    private final DoctorService doctors;
    private final AuditLogger audit;
    private final ReminderPlanner reminders;
    private final RecallService recalls;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AppointmentService(AppointmentRepository appointments, PatientRepository patients,
                              DoctorService doctors, AuditLogger audit, ReminderPlanner reminders,
                              RecallService recalls, JdbcTemplate jdbc, Clock clock) {
        this.appointments = appointments;
        this.patients = patients;
        this.doctors = doctors;
        this.audit = audit;
        this.reminders = reminders;
        this.recalls = recalls;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    // -- booking -------------------------------------------------------------

    @Transactional
    public AppointmentResponse book(BookAppointmentRequest request, CurrentUser user) {
        return book(request, user.userId(), BookingSource.RECEPTION);
    }

    /**
     * Books on behalf of whoever is given: every booking, from the desk or
     * from the public page, goes through here and meets the same checks.
     *
     * @param userId the member of staff; null when the patient booked online
     */
    @Transactional
    public AppointmentResponse book(BookAppointmentRequest request, UUID userId, BookingSource source) {
        LocalDate today = LocalDate.now(clock);
        boolean walkIn = request.type() == AppointmentType.WALK_IN;
        LocalDate date = walkIn ? today : request.appointmentDate();
        LocalTime slotTime = walkIn ? null : request.slotTime();

        if (!walkIn) {
            if (date == null) {
                throw new InvalidFieldException("appointmentDate", "Date is required");
            }
            if (slotTime == null) {
                throw new InvalidFieldException("slotTime", "Time is required");
            }
            if (date.isBefore(today)) {
                throw new InvalidFieldException("appointmentDate", "Date cannot be in the past");
            }
            if (date.isAfter(today.plusDays(MAX_DAYS_AHEAD))) {
                throw new InvalidFieldException("appointmentDate",
                        "Appointments can be booked up to " + MAX_DAYS_AHEAD + " days ahead");
            }
        }

        StaffUser doctor = doctors.requireActiveDoctor(request.doctorId());

        // Locking the patient row makes bookings for one patient run one at a
        // time, so a double-clicked form cannot slip past the duplicate check.
        Patient patient = lockPatient(request.patientId());

        if (!walkIn) {
            requireBookableSlot(doctor.getId(), date, slotTime, today);
        }

        if (appointments.existsForPatient(patient.getId(), doctor.getId(), date, AppointmentStatus.LIVE)) {
            throw new ConflictException(DUPLICATE_APPOINTMENT,
                    patient.getFullName() + " already has an appointment with " + doctor.getFullName()
                            + " on this day.");
        }
        if (!walkIn && appointments.findHeldSlots(doctor.getId(), date, AppointmentStatus.RELEASES_SLOT)
                .contains(slotTime)) {
            throw slotTaken();
        }

        Appointment appointment = new Appointment(patient, doctor, date, slotTime, request.type(),
                blankToNull(request.reason()), userId, source);
        if (walkIn) {
            lockQueue(doctor.getId(), date);
            appointment.checkIn(appointments.findMaxToken(doctor.getId(), date) + 1, clock.instant());
        }

        try {
            appointments.saveAndFlush(appointment);
        } catch (DataIntegrityViolationException e) {
            // Two people booked the same free slot at the same moment: the
            // unique index let exactly one through.
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(LIVE_SLOT_INDEX)) {
                throw slotTaken();
            }
            throw e;
        }

        audit.record(userId, walkIn ? "APPOINTMENT_WALK_IN" : "APPOINTMENT_BOOKED", "APPOINTMENT",
                appointment.getId(), null, snapshot(appointment));
        // Queues the WhatsApp confirmation and reminder, in this transaction.
        reminders.appointmentBooked(appointment);
        AppointmentResponse response = AppointmentResponse.from(appointment);
        recalls.patientChanged(patient.getId());
        return response;
    }

    private void requireBookableSlot(UUID doctorId, LocalDate date, LocalTime slotTime, LocalDate today) {
        List<SlotGrid.Session> sessions = doctors.sessionsOn(doctorId, date.getDayOfWeek().getValue());
        if (sessions.isEmpty()) {
            throw new InvalidFieldException("appointmentDate", "The doctor does not see patients on this day");
        }
        SlotGrid.Session session = SlotGrid.sessionFor(slotTime, sessions)
                .orElseThrow(() -> new InvalidFieldException("slotTime",
                        "This is not one of the doctor's appointment times"));
        if (date.equals(today) && hasPassed(slotTime, session.slotMinutes())) {
            throw new InvalidFieldException("slotTime", "This time has already passed");
        }
    }

    /** A slot counts as passed once it has ended, so a patient running late can still be booked into it. */
    private boolean hasPassed(LocalTime slotTime, int slotMinutes) {
        int slotEnd = slotTime.getHour() * 60 + slotTime.getMinute() + slotMinutes;
        LocalTime now = LocalTime.now(clock);
        return slotEnd <= now.getHour() * 60 + now.getMinute();
    }

    private static ConflictException slotTaken() {
        return new ConflictException(SLOT_TAKEN, "This time has just been booked. Please choose another.");
    }

    // -- slots ---------------------------------------------------------------

    @Transactional(readOnly = true)
    public SlotsResponse slots(UUID doctorId, LocalDate date) {
        StaffUser doctor = doctors.requireActiveDoctor(doctorId);
        LocalDate today = LocalDate.now(clock);
        List<SlotGrid.Session> sessions = doctors.sessionsOn(doctor.getId(), date.getDayOfWeek().getValue());
        Set<LocalTime> held = new HashSet<>(
                appointments.findHeldSlots(doctor.getId(), date, AppointmentStatus.RELEASES_SLOT));
        boolean bookableDate = !date.isBefore(today) && !date.isAfter(today.plusDays(MAX_DAYS_AHEAD));

        List<Slot> slots = new ArrayList<>();
        for (LocalTime time : SlotGrid.slotTimes(sessions)) {
            int slotMinutes = SlotGrid.sessionFor(time, sessions).map(SlotGrid.Session::slotMinutes).orElse(0);
            boolean passed = date.equals(today) && hasPassed(time, slotMinutes);
            slots.add(new Slot(time, bookableDate && !passed && !held.contains(time)));
        }
        return new SlotsResponse(doctor.getId(), date, !sessions.isEmpty(), slots);
    }

    // -- reading -------------------------------------------------------------

    @Transactional(readOnly = true)
    public AppointmentResponse get(UUID id) {
        return appointments.findWithDetails(id).map(AppointmentResponse::from)
                .orElseThrow(AppointmentService::notFound);
    }

    /**
     * Appointments from {@code from} to {@code to} inclusive, in the order a
     * clinic works through a day. Both dates default to today. {@code doctorId}
     * and {@code statuses} narrow the list when given.
     */
    @Transactional(readOnly = true)
    public List<AppointmentResponse> list(LocalDate from, LocalDate to, UUID doctorId,
                                          Set<AppointmentStatus> statuses) {
        LocalDate today = LocalDate.now(clock);
        LocalDate start = from != null ? from : (to != null ? to : today);
        LocalDate end = to != null ? to : start;
        if (end.isBefore(start)) {
            throw new InvalidFieldException("to", "End date must not be before the start date");
        }
        if (ChronoUnit.DAYS.between(start, end) >= MAX_RANGE_DAYS) {
            throw new InvalidFieldException("to", "The date range can cover at most " + MAX_RANGE_DAYS + " days");
        }

        Specification<Appointment> spec = (root, query, cb) -> {
            if (!Long.class.equals(query.getResultType()) && !long.class.equals(query.getResultType())) {
                root.fetch("patient");
                root.fetch("doctor");
            }
            List<Predicate> all = new ArrayList<>();
            all.add(cb.between(root.get("appointmentDate"), start, end));
            if (doctorId != null) {
                all.add(cb.equal(root.get("doctor").get("id"), doctorId));
            }
            if (statuses != null && !statuses.isEmpty()) {
                all.add(root.get("status").in(statuses));
            }
            return cb.and(all.toArray(Predicate[]::new));
        };

        return appointments.findAll(spec).stream()
                .sorted(DAY_ORDER)
                .map(AppointmentResponse::from)
                .toList();
    }

    /** By date, then by the time the patient is expected or arrived, then by token. */
    private static final Comparator<Appointment> DAY_ORDER = Comparator
            .comparing(Appointment::getAppointmentDate)
            .thenComparing(AppointmentService::orderingTime, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Appointment::getTokenNumber, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Appointment::getCreatedAt);

    private static LocalTime orderingTime(Appointment appointment) {
        if (appointment.getSlotTime() != null) {
            return appointment.getSlotTime();
        }
        return appointment.getCheckedInAt() == null
                ? null
                : LocalTime.ofInstant(appointment.getCheckedInAt(), com.clinicpilot.config.ClockConfig.CLINIC_ZONE);
    }

    // -- status changes ------------------------------------------------------

    /**
     * Checks the patient in and gives them the next queue token for that
     * doctor and day. Safe under concurrent check-ins: see {@link #lockQueue}.
     */
    @Transactional
    public AppointmentResponse checkIn(UUID id, CurrentUser user) {
        Appointment appointment = lockAppointment(id);
        requireTransition(appointment, AppointmentStatus.CHECKED_IN);
        if (!appointment.getAppointmentDate().equals(LocalDate.now(clock))) {
            throw new ConflictException(NOT_TODAY, "Only today's appointments can be checked in.");
        }
        AppointmentStatus before = appointment.getStatus();

        UUID doctorId = appointment.getDoctor().getId();
        lockQueue(doctorId, appointment.getAppointmentDate());
        int token = appointments.findMaxToken(doctorId, appointment.getAppointmentDate()) + 1;
        appointment.checkIn(token, clock.instant());

        return saved(appointment, before, "APPOINTMENT_CHECKED_IN", user);
    }

    @Transactional
    public AppointmentResponse start(UUID id, CurrentUser user) {
        Appointment appointment = lockAppointment(id);
        requireTransition(appointment, AppointmentStatus.IN_CONSULTATION);
        AppointmentStatus before = appointment.getStatus();
        appointment.startConsultation(clock.instant());
        return saved(appointment, before, "APPOINTMENT_STARTED", user);
    }

    @Transactional
    public AppointmentResponse complete(UUID id, LocalDate followUpDate, CurrentUser user) {
        return complete(id, new FollowUpDetails(followUpDate, null, null), user);
    }

    /**
     * Ends the visit. If the doctor asked the patient to come back, the
     * follow-up is recorded as a patient recall in the same transaction.
     */
    @Transactional
    public AppointmentResponse complete(UUID id, FollowUpDetails followUp, CurrentUser user) {
        LocalDate followUpDate = followUp == null ? null : followUp.followUpDate();
        Appointment appointment = lockAppointment(id);
        requireTransition(appointment, AppointmentStatus.COMPLETED);
        if (followUpDate != null) {
            LocalDate today = LocalDate.now(clock);
            if (!followUpDate.isAfter(today) || !followUpDate.isAfter(appointment.getAppointmentDate())) {
                throw new InvalidFieldException("followUpDate", "The follow-up date must be after today");
            }
            if (followUpDate.isAfter(today.plusDays(MAX_FOLLOW_UP_DAYS))) {
                throw new InvalidFieldException("followUpDate", "The follow-up date can be at most a year ahead");
            }
        }
        AppointmentStatus before = appointment.getStatus();
        appointment.complete(clock.instant(), followUpDate);
        AppointmentResponse response = saved(appointment, before, "APPOINTMENT_COMPLETED", user);
        // The patient came back: recalls from earlier visits are completed.
        recalls.patientChanged(response.patient().id());
        if (followUpDate != null) {
            // Also plans the WhatsApp reminder, if the patient has agreed to messages.
            recalls.consultationCompleted(appointment, followUp, user);
        }
        return response;
    }

    /** Cancels a booked or waiting appointment and frees its time slot. A queue token is never reused. */
    @Transactional
    public AppointmentResponse cancel(UUID id, String reason, CurrentUser user) {
        Appointment appointment = lockAppointment(id);
        requireTransition(appointment, AppointmentStatus.CANCELLED);
        AppointmentStatus before = appointment.getStatus();
        appointment.cancel(blankToNull(reason), clock.instant());
        AppointmentResponse response = saved(appointment, before, "APPOINTMENT_CANCELLED", user);
        reminders.appointmentClosed(appointment.getId());
        recalls.patientChanged(response.patient().id());
        return response;
    }

    @Transactional
    public AppointmentResponse markNoShow(UUID id, CurrentUser user) {
        Appointment appointment = lockAppointment(id);
        requireTransition(appointment, AppointmentStatus.NO_SHOW);
        if (appointment.getAppointmentDate().isAfter(LocalDate.now(clock))) {
            throw new ConflictException(NOT_TODAY, "A future appointment cannot be marked as a no-show.");
        }
        AppointmentStatus before = appointment.getStatus();
        appointment.markNoShow();
        AppointmentResponse response = saved(appointment, before, "APPOINTMENT_NO_SHOW", user);
        reminders.appointmentClosed(appointment.getId());
        recalls.patientChanged(response.patient().id());
        return response;
    }

    /**
     * Marks every appointment of the current clinic from an earlier day that
     * is still only booked as a no-show: the patient never arrived. Run by
     * the scheduler, so the audit entry has no user. Patients who did arrive
     * (checked in or in consultation) are never touched.
     *
     * @return how many appointments were marked
     */
    @Transactional
    public int markOverdueNoShows() {
        List<Appointment> overdue = appointments.findBookedBeforeForUpdate(LocalDate.now(clock));
        for (Appointment appointment : overdue) {
            UUID patientId = appointment.getPatient().getId();
            appointment.markNoShow();
            appointments.saveAndFlush(appointment);
            audit.record(null, "APPOINTMENT_NO_SHOW", "APPOINTMENT", appointment.getId(),
                    Map.of("status", AppointmentStatus.BOOKED.name()),
                    Map.of("status", AppointmentStatus.NO_SHOW.name(), "automatic", "DAY_ENDED"));
            reminders.appointmentClosed(appointment.getId());
            recalls.patientChanged(patientId);
        }
        return overdue.size();
    }

    private AppointmentResponse saved(Appointment appointment, AppointmentStatus before, String action,
                                      CurrentUser user) {
        appointments.saveAndFlush(appointment);
        Map<String, Object> newValue = new LinkedHashMap<>();
        newValue.put("status", appointment.getStatus().name());
        if (appointment.getTokenNumber() != null) {
            newValue.put("tokenNumber", appointment.getTokenNumber());
        }
        if (appointment.getCancelReason() != null) {
            newValue.put("cancelReason", appointment.getCancelReason());
        }
        audit.record(user.userId(), action, "APPOINTMENT", appointment.getId(),
                Map.of("status", before.name()), newValue);
        return AppointmentResponse.from(appointment);
    }

    private static void requireTransition(Appointment appointment, AppointmentStatus next) {
        if (!appointment.getStatus().canBecome(next)) {
            throw new ConflictException(INVALID_STATUS,
                    "This appointment is " + label(appointment.getStatus()) + " and cannot be changed to "
                            + label(next) + ".");
        }
    }

    private static String label(AppointmentStatus status) {
        return status.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }

    // -- locks ---------------------------------------------------------------

    private Appointment lockAppointment(UUID id) {
        return appointments.findForUpdate(id).orElseThrow(AppointmentService::notFound);
    }

    private Patient lockPatient(UUID patientId) {
        List<UUID> locked = jdbc.queryForList(
                "select id from patients where id = ? and deleted_at is null for update", UUID.class, patientId);
        if (locked.isEmpty()) {
            throw new NotFoundException("Patient not found");
        }
        return patients.findOneById(patientId).orElseThrow(() -> new NotFoundException("Patient not found"));
    }

    /**
     * Takes a lock for one doctor's queue on one day, held until the
     * transaction ends. Everyone assigning a token for that queue waits here
     * in turn, so each reads the previous token only after it is committed
     * and numbers come out 1, 2, 3 with no repeats. The unique constraint on
     * (clinic, doctor, date, token) is the backstop. Other doctors and other
     * days are not held up.
     */
    private void lockQueue(UUID doctorId, LocalDate date) {
        String key = "queue:" + TenantContext.require() + ":" + doctorId + ":" + date;
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))",
                (ResultSetExtractor<Void>) rs -> null, key);
    }

    // -- helpers -------------------------------------------------------------

    private static Map<String, Object> snapshot(Appointment appointment) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("patientId", appointment.getPatient().getId().toString());
        values.put("doctorId", appointment.getDoctor().getId().toString());
        values.put("appointmentDate", appointment.getAppointmentDate().toString());
        values.put("slotTime", appointment.getSlotTime() == null ? null : appointment.getSlotTime().toString());
        values.put("type", appointment.getType().name());
        values.put("source", appointment.getBookingSource().name());
        values.put("status", appointment.getStatus().name());
        values.put("tokenNumber", appointment.getTokenNumber());
        return values;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static NotFoundException notFound() {
        return new NotFoundException("Appointment not found");
    }
}
