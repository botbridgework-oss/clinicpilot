package com.clinicpilot.onlinebooking;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Date;
import java.sql.Time;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.clinicpilot.appointment.AppointmentDtos.BookAppointmentRequest;
import com.clinicpilot.appointment.AppointmentService;
import com.clinicpilot.appointment.AppointmentType;
import com.clinicpilot.appointment.BookingSource;
import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.ConflictException;
import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.common.PhoneNumberPolicy;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.BookingSettings;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.BookingView;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.CancelBookingRequest;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.ChangeView;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.Confirmation;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.DoctorPage;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.FreeDay;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.OnlineBookingRequest;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.PublicBookingPage;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.PublicDoctor;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.QueueView;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.RescheduleBookingRequest;
import com.clinicpilot.patient.PatientService;
import com.clinicpilot.security.tenant.TenantContext;
import com.clinicpilot.staff.DoctorService;
import com.clinicpilot.staff.DoctorService.SessionDto;
import com.clinicpilot.staff.SlotGrid;

/**
 * Booking by the patients themselves. Anyone can reach this, so it says
 * nothing about patients: free times are listed but taken ones are not
 * mentioned, a refusal reads the same whether the number has too many
 * bookings or already has one that day, and a booking can be seen only
 * through the private link given to whoever made it.
 *
 * <p>The booking itself is made by {@link AppointmentService}, so an online
 * booking meets the same rules as one from the desk.
 */
@Service
public class PublicBookingService {

    static final String REFUSED = "BOOKING_REFUSED";
    static final String CHANGE_NOT_POSSIBLE = "CHANGE_NOT_POSSIBLE";

    /** Bookings one clinic takes online in an hour, from everyone together. */
    static final int MAX_PER_CLINIC_PER_HOUR = 60;
    /** Bookings made with one number in a day, cancelled ones included. */
    static final int MAX_PER_PHONE_PER_DAY = 5;
    /** Enough for a family sharing one phone. */
    static final int MAX_UPCOMING_PER_PHONE = 3;
    static final int MAX_REQUESTS_PER_BOOKING = 5;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final OnlineBookingDeskService desk;
    private final DoctorService doctors;
    private final PatientService patients;
    private final AppointmentService appointments;
    private final PhoneNumberPolicy phonePolicy;
    private final AuditLogger audit;
    private final Clock clock;

    public PublicBookingService(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                                OnlineBookingDeskService desk, DoctorService doctors, PatientService patients,
                                AppointmentService appointments, PhoneNumberPolicy phonePolicy, AuditLogger audit,
                                Clock clock) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.desk = desk;
        this.doctors = doctors;
        this.patients = patients;
        this.appointments = appointments;
        this.phonePolicy = phonePolicy;
        this.audit = audit;
        this.clock = clock;
    }

    // -- the clinic's booking page --------------------------------------------

    public PublicBookingPage page(String token) {
        return inClinic(clinicOf(token), () -> {
            requireEnabled();
            Clinic clinic = clinic();
            return new PublicBookingPage(clinic.name(), clinic.phone(), doctors.listDoctors().stream()
                    .map(doctor -> new PublicDoctor(doctor.id(), doctor.fullName(), doctor.specialization()))
                    .toList());
        });
    }

    /** A doctor's own page, for clinics that chose to be listed. */
    public DoctorPage doctorPage(String slug) {
        return jdbc.query("select * from public_doctor_page(?)", (rs, n) -> {
            UUID doctorId = rs.getObject("doctor_id", UUID.class);
            List<SessionDto> hours = inClinic(rs.getObject("clinic_id", UUID.class), () -> doctors.getSchedule(doctorId));
            return new DoctorPage(doctorId, rs.getString("doctor_name"), rs.getString("qualification"),
                    rs.getString("speciality"), rs.getString("clinic_name"), rs.getString("clinic_phone"),
                    rs.getString("address"), rs.getString("city"), rs.getString("state"), rs.getString("pincode"),
                    hours, rs.getString("booking_token"));
        }, slug).stream().findFirst().orElseThrow(() -> new NotFoundException("This doctor's page is not available"));
    }

    public List<FreeDay> freeTimes(String token, UUID doctorId) {
        return inClinic(clinicOf(token), () -> freeDays(doctorId, requireEnabled()));
    }

    public Confirmation book(String token, OnlineBookingRequest request) {
        UUID clinicId = clinicOf(token);
        if (request.leaveBlank() != null && !request.leaveBlank().isBlank()) {
            throw refused();
        }
        try {
            return inClinic(clinicId, () -> bookHere(request));
        } catch (ConflictException e) {
            // The desk's wording names the patient; a stranger must not learn who is booked.
            throw AppointmentService.DUPLICATE_APPOINTMENT.equals(e.getCode()) ? refused() : e;
        }
    }

    private Confirmation bookHere(OnlineBookingRequest request) {
        BookingSettings settings = requireEnabled();
        String phone = phonePolicy.normalize(request.phone());
        // One clinic's online bookings are counted and made one at a time, so the limits hold.
        // The desk does not wait here; between the two, the slot index decides.
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", (ResultSetExtractor<Void>) rs -> null,
                "online-booking:" + TenantContext.require());
        requireWithinLimits(phone);
        requireInWindow(request.date(), request.time(), settings);

        UUID patientId = patients.findOrRegisterOnline(request.fullName(), phone, request.gender(),
                request.whatsappOptIn());
        UUID appointmentId = appointments.book(new BookAppointmentRequest(patientId, request.doctorId(),
                        AppointmentType.SCHEDULED, request.date(), request.time(), null),
                null, request.fromQr() ? BookingSource.QR : BookingSource.DIRECT_LINK).id();

        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String manageToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("""
                insert into online_bookings (clinic_id, appointment_id, booked_name, booked_phone, manage_token_hash)
                values (?, ?, ?, ?, ?)
                """, TenantContext.require(), appointmentId, request.fullName().trim().replaceAll("\\s+", " "), phone,
                hash(manageToken));
        return new Confirmation(manageToken, viewHere(hash(manageToken)));
    }

    private void requireWithinLimits(String phone) {
        UUID clinicId = TenantContext.require();
        Integer lastHour = jdbc.queryForObject("""
                select count(*) from online_bookings where clinic_id = ? and created_at > now() - interval '1 hour'
                """, Integer.class, clinicId);
        if (lastHour >= MAX_PER_CLINIC_PER_HOUR) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Online booking is very busy just now. Please try again later or call the clinic.");
        }
        Integer lastDay = jdbc.queryForObject("""
                select count(*) from online_bookings
                where clinic_id = ? and booked_phone = ? and created_at > now() - interval '1 day'
                """, Integer.class, clinicId, phone);
        Integer upcoming = jdbc.queryForObject("""
                select count(*) from online_bookings b
                join appointments a on a.clinic_id = b.clinic_id and a.id = b.appointment_id
                where b.clinic_id = ? and b.booked_phone = ? and a.status = 'BOOKED' and a.appointment_date >= ?
                """, Integer.class, clinicId, phone, Date.valueOf(LocalDate.now(clock)));
        if (lastDay >= MAX_PER_PHONE_PER_DAY || upcoming >= MAX_UPCOMING_PER_PHONE) {
            throw refused();
        }
    }

    private static ConflictException refused() {
        return new ConflictException(REFUSED, "This booking could not be made online. Please call the clinic.");
    }

    // -- free times -----------------------------------------------------------

    /** Every date the doctor has a free time on, as far ahead as the clinic allows. */
    private List<FreeDay> freeDays(UUID doctorId, BookingSettings settings) {
        Map<Integer, List<SlotGrid.Session>> sessions = new LinkedHashMap<>();
        doctors.getSchedule(doctorId).forEach(s -> sessions.computeIfAbsent(s.weekday(), day -> new ArrayList<>())
                .add(new SlotGrid.Session(s.startTime(), s.endTime(), s.slotMinutes())));
        LocalDate today = LocalDate.now(clock);
        LocalDate last = today.plusDays(settings.maxDaysAhead());
        Set<LocalDateTime> held = new HashSet<>(jdbc.query("""
                select appointment_date, slot_time from appointments
                where clinic_id = ? and doctor_id = ? and appointment_date between ? and ?
                  and slot_time is not null and status not in ('CANCELLED', 'NO_SHOW')
                """, (rs, n) -> rs.getDate(1).toLocalDate().atTime(rs.getTime(2).toLocalTime()),
                TenantContext.require(), doctorId, Date.valueOf(today), Date.valueOf(last)));
        LocalDateTime earliest = LocalDateTime.now(clock).plusMinutes(settings.minNoticeMinutes());

        List<FreeDay> days = new ArrayList<>();
        for (LocalDate date = today; !date.isAfter(last); date = date.plusDays(1)) {
            LocalDate day = date;
            List<LocalTime> times = SlotGrid.slotTimes(sessions.getOrDefault(day.getDayOfWeek().getValue(), List.of()))
                    .stream()
                    .filter(time -> !day.atTime(time).isBefore(earliest) && !held.contains(day.atTime(time)))
                    .toList();
            if (!times.isEmpty()) {
                days.add(new FreeDay(day, times));
            }
        }
        return days;
    }

    /** The clinic's own limits; the doctor's hours and the free slot are checked when booking. */
    private void requireInWindow(LocalDate date, LocalTime time, BookingSettings settings) {
        if (date.isAfter(LocalDate.now(clock).plusDays(settings.maxDaysAhead()))) {
            throw new InvalidFieldException("date", "This date is too far ahead to book online");
        }
        if (date.atTime(time).isBefore(LocalDateTime.now(clock).plusMinutes(settings.minNoticeMinutes()))) {
            throw new InvalidFieldException("time", "This time is too soon to book online. Please call the clinic.");
        }
    }

    // -- the patient's private link -------------------------------------------

    public BookingView view(String manageToken) {
        String hash = hash(manageToken);
        return inClinic(clinicOfBooking(hash), () -> viewHere(hash));
    }

    public List<FreeDay> freeTimesFor(String manageToken) {
        String hash = hash(manageToken);
        return inClinic(clinicOfBooking(hash), () -> freeDays(load(hash, false).doctorId(), requireEnabled()));
    }

    public BookingView requestCancel(String manageToken, CancelBookingRequest request) {
        return requestChange(manageToken, null, null, request.note());
    }

    public BookingView requestReschedule(String manageToken, RescheduleBookingRequest request) {
        return requestChange(manageToken, request.date(), request.time(), request.note());
    }

    /** Asks the front desk; nothing about the appointment changes until they accept. */
    private BookingView requestChange(String manageToken, LocalDate date, LocalTime time, String note) {
        String hash = hash(manageToken);
        return inClinic(clinicOfBooking(hash), () -> {
            Booking booking = load(hash, true);
            BookingView current = viewHere(hash);
            if (!current.canRequestChange()) {
                throw new ConflictException(CHANGE_NOT_POSSIBLE,
                        "This booking cannot be changed online now. Please call the clinic.");
            }
            if (date != null) {
                BookingSettings settings = requireEnabled();
                requireInWindow(date, time, settings);
                boolean free = freeDays(booking.doctorId(), settings).stream()
                        .anyMatch(day -> day.date().equals(date) && day.times().contains(time));
                if (!free) {
                    throw new ConflictException(AppointmentService.SLOT_TAKEN,
                            "This time is not free any more. Please choose another.");
                }
            }
            UUID requestId = jdbc.queryForObject("""
                    insert into booking_change_requests
                        (clinic_id, online_booking_id, appointment_id, type, requested_date, requested_time, note)
                    values (?, ?, ?, ?, ?, ?, ?) returning id
                    """, UUID.class, TenantContext.require(), booking.id(), booking.appointmentId(),
                    date == null ? "CANCEL" : "RESCHEDULE", date == null ? null : Date.valueOf(date),
                    time == null ? null : Time.valueOf(time), note == null || note.isBlank() ? null : note.trim());
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("type", date == null ? "CANCEL" : "RESCHEDULE");
            values.put("appointmentId", booking.appointmentId().toString());
            if (date != null) {
                values.put("requested", date + " " + time);
            }
            audit.record(null, "BOOKING_CHANGE_REQUESTED", "BOOKING_CHANGE_REQUEST", requestId, null, values);
            return viewHere(hash);
        });
    }

    private BookingView viewHere(String hash) {
        Booking booking = load(hash, false);
        List<ChangeView> requests = jdbc.query("""
                select type, requested_date, requested_time, status from booking_change_requests
                where clinic_id = ? and online_booking_id = ? order by created_at desc, id
                """, (rs, n) -> new ChangeView(rs.getString(1), OnlineBookingDeskService.localDate(rs.getDate(2)),
                        OnlineBookingDeskService.localTime(rs.getTime(3)), rs.getString(4)),
                TenantContext.require(), booking.id());
        boolean waiting = !requests.isEmpty() && "PENDING".equals(requests.get(0).status());
        boolean open = "BOOKED".equals(booking.status()) && !waiting && requests.size() < MAX_REQUESTS_PER_BOOKING
                && booking.date().atTime(booking.time()).isAfter(LocalDateTime.now(clock));
        Clinic clinic = clinic();
        return new BookingView(clinic.name(), clinic.phone(), booking.doctorId(), booking.doctorName(),
                booking.date(), booking.time(), booking.status(), open, open && desk.settings().enabled(),
                requests.isEmpty() ? null : requests.get(0), queue(booking));
    }

    /** The same order as the staff queue: one line per doctor and day, by token. */
    private QueueView queue(Booking booking) {
        return jdbc.query("""
                        select mine.token_number,
                               count(*) filter (where other.status = 'CHECKED_IN'
                                                  and other.token_number < mine.token_number) as ahead,
                               max(other.token_number) filter (where other.status = 'IN_CONSULTATION') as now_seeing
                        from appointments mine
                        join appointments other on other.clinic_id = mine.clinic_id
                             and other.doctor_id = mine.doctor_id and other.appointment_date = mine.appointment_date
                        where mine.clinic_id = ? and mine.id = ? and mine.appointment_date = ?
                          and mine.status in ('CHECKED_IN', 'IN_CONSULTATION')
                        group by mine.token_number
                        """,
                        (rs, n) -> new QueueView(rs.getInt("token_number"), rs.getInt("ahead"),
                                rs.getObject("now_seeing", Integer.class)),
                        TenantContext.require(), booking.appointmentId(), Date.valueOf(LocalDate.now(clock)))
                .stream().findFirst().orElse(null);
    }

    /** @param lock hold the booking until the transaction ends, so two requests run one after the other */
    private Booking load(String hash, boolean lock) {
        return jdbc.query("""
                        select b.id, a.id as appointment_id, a.doctor_id, d.full_name, a.appointment_date, a.slot_time,
                               a.status
                        from online_bookings b
                        join appointments a on a.clinic_id = b.clinic_id and a.id = b.appointment_id
                        join users d on d.clinic_id = a.clinic_id and d.id = a.doctor_id
                        where b.clinic_id = ? and b.manage_token_hash = ?
                        """ + (lock ? " for update of b" : ""),
                        (rs, n) -> new Booking(rs.getObject("id", UUID.class),
                                rs.getObject("appointment_id", UUID.class), rs.getObject("doctor_id", UUID.class),
                                rs.getString("full_name"), rs.getDate("appointment_date").toLocalDate(),
                                rs.getTime("slot_time").toLocalTime(), rs.getString("status")),
                        TenantContext.require(), hash)
                .stream().findFirst().orElseThrow(PublicBookingService::noSuchBooking);
    }

    // -- which clinic ---------------------------------------------------------

    private UUID clinicOf(String token) {
        if (token == null || token.length() < 32 || token.length() > 64) {
            throw notAvailable();
        }
        return jdbc.queryForList("select clinic_id from self_registration_find_clinic(?)", UUID.class, token)
                .stream().findFirst().orElseThrow(PublicBookingService::notAvailable);
    }

    private UUID clinicOfBooking(String hash) {
        return jdbc.queryForList("select * from online_booking_find_clinic(?)", UUID.class, hash)
                .stream().findFirst().orElseThrow(PublicBookingService::noSuchBooking);
    }

    private <T> T inClinic(UUID clinicId, Supplier<T> work) {
        return TenantContext.callAs(clinicId, () -> transactions.execute(status -> work.get()));
    }

    private BookingSettings requireEnabled() {
        BookingSettings settings = desk.settings();
        if (!settings.enabled()) {
            throw notAvailable();
        }
        return settings;
    }

    private Clinic clinic() {
        return jdbc.queryForObject("select name, phone from clinics where id = ?",
                (rs, n) -> new Clinic(rs.getString(1), rs.getString(2)), TenantContext.require());
    }

    private static NotFoundException notAvailable() {
        return new NotFoundException("Online booking is not available. Please call the clinic.");
    }

    private static NotFoundException noSuchBooking() {
        return new NotFoundException("This booking link is not valid. Please call the clinic.");
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Clinic(String name, String phone) {
    }

    private record Booking(UUID id, UUID appointmentId, UUID doctorId, String doctorName, LocalDate date,
                           LocalTime time, String status) {
    }
}
