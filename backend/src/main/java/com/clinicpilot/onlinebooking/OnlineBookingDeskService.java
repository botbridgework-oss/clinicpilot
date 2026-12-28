package com.clinicpilot.onlinebooking;

import java.sql.Date;
import java.sql.Time;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.appointment.AppointmentDtos.BookAppointmentRequest;
import com.clinicpilot.appointment.AppointmentService;
import com.clinicpilot.appointment.AppointmentType;
import com.clinicpilot.appointment.BookingSource;
import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.BookingSettings;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.ChangeRequestRow;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.DeskView;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.DoctorPageLink;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.OnlineBookingRow;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.security.tenant.TenantContext;

/** What staff do about online booking: switch it on, see what came in, and answer change requests. */
@Service
public class OnlineBookingDeskService {

    private static final int MAX_ROWS = 50;
    static final BookingSettings DEFAULTS = new BookingSettings(false, 30, 60, false);

    private final JdbcTemplate jdbc;
    private final AppointmentService appointments;
    private final AuditLogger audit;
    private final Clock clock;

    public OnlineBookingDeskService(JdbcTemplate jdbc, AppointmentService appointments, AuditLogger audit,
                                    Clock clock) {
        this.jdbc = jdbc;
        this.appointments = appointments;
        this.audit = audit;
        this.clock = clock;
    }

    // -- settings -------------------------------------------------------------

    @Transactional(readOnly = true)
    public BookingSettings settings() {
        return jdbc.query("""
                        select enabled, max_days_ahead, min_notice_minutes, listed
                        from booking_settings where clinic_id = ?
                        """,
                        (rs, n) -> new BookingSettings(rs.getBoolean(1), rs.getInt(2), rs.getInt(3),
                                rs.getBoolean(4)),
                        TenantContext.require())
                .stream().findFirst().orElse(DEFAULTS);
    }

    @Transactional
    public BookingSettings change(BookingSettings settings, CurrentUser user) {
        if (!(user.isDoctor() && user.owner())) {
            throw new AccessDeniedException("Only the clinic owner can change online booking");
        }
        BookingSettings before = settings();
        jdbc.update("""
                insert into booking_settings (clinic_id, enabled, max_days_ahead, min_notice_minutes, listed,
                                              updated_by)
                values (?, ?, ?, ?, ?, ?)
                on conflict (clinic_id) do update
                set enabled = excluded.enabled, max_days_ahead = excluded.max_days_ahead,
                    min_notice_minutes = excluded.min_notice_minutes, listed = excluded.listed,
                    updated_by = excluded.updated_by
                """, TenantContext.require(), settings.enabled(), settings.maxDaysAhead(),
                settings.minNoticeMinutes(), settings.listed(), user.userId());
        if (!before.equals(settings)) {
            audit.record(user.userId(), "ONLINE_BOOKING_SETTINGS_CHANGED", "CLINIC", TenantContext.require(),
                    describe(before), describe(settings));
        }
        return settings;
    }

    /** The clinic's doctors and their page addresses. The pages open only while the clinic is listed. */
    @Transactional(readOnly = true)
    public List<DoctorPageLink> doctorPages() {
        return jdbc.query("""
                select u.id, u.full_name, p.slug from doctor_pages p
                join users u on u.clinic_id = p.clinic_id and u.id = p.doctor_id
                where p.clinic_id = ? and u.role = 'DOCTOR' and u.active and u.deleted_at is null
                order by lower(u.full_name), u.id
                """, (rs, n) -> new DoctorPageLink(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)),
                TenantContext.require());
    }

    private static Map<String, Object> describe(BookingSettings settings) {
        return Map.of("enabled", settings.enabled(), "maxDaysAhead", settings.maxDaysAhead(),
                "minNoticeMinutes", settings.minNoticeMinutes(), "listed", settings.listed());
    }

    // -- the front desk -------------------------------------------------------

    @Transactional(readOnly = true)
    public DeskView desk(UUID doctorId) {
        String forDoctor = doctorId == null ? "" : " and a.doctor_id = ?";
        List<Object> args = new ArrayList<>(List.of(TenantContext.require(), Date.valueOf(LocalDate.now(clock))));
        if (doctorId != null) {
            args.add(doctorId);
        }
        List<OnlineBookingRow> bookings = jdbc.query("""
                select a.id, a.appointment_date, a.slot_time, a.booking_source, p.id as patient_id, p.patient_code,
                       p.full_name, p.phone, b.booked_name, d.full_name as doctor_name, b.created_at
                from online_bookings b
                join appointments a on a.clinic_id = b.clinic_id and a.id = b.appointment_id
                join patients p on p.clinic_id = a.clinic_id and p.id = a.patient_id
                join users d on d.clinic_id = a.clinic_id and d.id = a.doctor_id
                where b.clinic_id = ? and a.status = 'BOOKED' and a.appointment_date >= ?
                """ + forDoctor + " order by b.created_at desc, b.id limit " + MAX_ROWS,
                (rs, n) -> {
                    String name = rs.getString("full_name");
                    String booked = rs.getString("booked_name");
                    return new OnlineBookingRow(rs.getObject("id", UUID.class),
                            rs.getDate("appointment_date").toLocalDate(), rs.getTime("slot_time").toLocalTime(),
                            BookingSource.valueOf(rs.getString("booking_source")),
                            rs.getObject("patient_id", UUID.class), rs.getString("patient_code"), name,
                            rs.getString("phone"), booked.equalsIgnoreCase(name) ? null : booked,
                            rs.getString("doctor_name"), rs.getTimestamp("created_at").toInstant());
                }, args.toArray());
        List<ChangeRequestRow> requests = jdbc.query("""
                select r.id, r.type, a.id as appointment_id, a.appointment_date, a.slot_time, r.requested_date,
                       r.requested_time, r.note, p.id as patient_id, p.full_name, p.phone,
                       d.full_name as doctor_name, r.created_at
                from booking_change_requests r
                join appointments a on a.clinic_id = r.clinic_id and a.id = r.appointment_id
                join patients p on p.clinic_id = a.clinic_id and p.id = a.patient_id
                join users d on d.clinic_id = a.clinic_id and d.id = a.doctor_id
                where r.clinic_id = ? and r.status = 'PENDING' and a.status = 'BOOKED' and a.appointment_date >= ?
                """ + forDoctor + " order by r.created_at, r.id limit " + MAX_ROWS,
                (rs, n) -> new ChangeRequestRow(rs.getObject("id", UUID.class), rs.getString("type"),
                        rs.getObject("appointment_id", UUID.class), rs.getDate("appointment_date").toLocalDate(),
                        rs.getTime("slot_time").toLocalTime(), localDate(rs.getDate("requested_date")),
                        localTime(rs.getTime("requested_time")), rs.getString("note"),
                        rs.getObject("patient_id", UUID.class), rs.getString("full_name"), rs.getString("phone"),
                        rs.getString("doctor_name"), rs.getTimestamp("created_at").toInstant()),
                args.toArray());
        return new DeskView(bookings, requests);
    }

    /**
     * Does what the patient asked. A move cancels the appointment and books
     * the new time through the ordinary booking, so reminders, recalls, the
     * audit trail and the double-booking check all apply. It is one
     * transaction: if the new time has gone, the old appointment stands and
     * the request keeps waiting.
     */
    @Transactional
    public void accept(UUID requestId, CurrentUser user) {
        Pending request = lockPending(requestId);
        UUID newAppointment = null;
        if (request.date() == null) {
            appointments.cancel(request.appointmentId(), "Cancelled at the patient's request", user);
        } else {
            appointments.cancel(request.appointmentId(),
                    "Moved to " + request.date() + " " + request.time() + " at the patient's request", user);
            newAppointment = appointments.book(new BookAppointmentRequest(request.patientId(), request.doctorId(),
                    AppointmentType.SCHEDULED, request.date(), request.time(), request.reason()),
                    user.userId(), request.source()).id();
            jdbc.update("update online_bookings set appointment_id = ? where clinic_id = ? and id = ?",
                    newAppointment, TenantContext.require(), request.bookingId());
        }
        decide(requestId, "ACCEPTED", newAppointment, user);
    }

    /** Leaves the appointment as it is. */
    @Transactional
    public void decline(UUID requestId, CurrentUser user) {
        lockPending(requestId);
        decide(requestId, "DECLINED", null, user);
    }

    private void decide(UUID requestId, String status, UUID newAppointment, CurrentUser user) {
        jdbc.update("""
                update booking_change_requests
                set status = ?, new_appointment_id = ?, decided_by = ?, decided_at = now()
                where clinic_id = ? and id = ?
                """, status, newAppointment, user.userId(), TenantContext.require(), requestId);
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("status", status);
        if (newAppointment != null) {
            values.put("newAppointmentId", newAppointment.toString());
        }
        audit.record(user.userId(), "BOOKING_CHANGE_" + status, "BOOKING_CHANGE_REQUEST", requestId,
                Map.of("status", "PENDING"), values);
    }

    private Pending lockPending(UUID requestId) {
        return jdbc.query("""
                        select r.online_booking_id, r.appointment_id, r.requested_date, r.requested_time,
                               a.patient_id, a.doctor_id, a.reason, a.booking_source
                        from booking_change_requests r
                        join appointments a on a.clinic_id = r.clinic_id and a.id = r.appointment_id
                        where r.clinic_id = ? and r.id = ? and r.status = 'PENDING'
                        for update of r
                        """,
                        (rs, n) -> new Pending(rs.getObject("online_booking_id", UUID.class),
                                rs.getObject("appointment_id", UUID.class), localDate(rs.getDate("requested_date")),
                                localTime(rs.getTime("requested_time")), rs.getObject("patient_id", UUID.class),
                                rs.getObject("doctor_id", UUID.class), rs.getString("reason"),
                                BookingSource.valueOf(rs.getString("booking_source"))),
                        TenantContext.require(), requestId)
                .stream().findFirst()
                .orElseThrow(() -> new NotFoundException("This request is no longer waiting"));
    }

    static LocalDate localDate(Date date) {
        return date == null ? null : date.toLocalDate();
    }

    static LocalTime localTime(Time time) {
        return time == null ? null : time.toLocalTime();
    }

    private record Pending(UUID bookingId, UUID appointmentId, LocalDate date, LocalTime time, UUID patientId,
                           UUID doctorId, String reason, BookingSource source) {
    }
}
