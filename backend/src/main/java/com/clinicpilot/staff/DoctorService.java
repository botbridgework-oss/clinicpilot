package com.clinicpilot.staff;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.security.CurrentUser;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

@Service
public class DoctorService {

    private final StaffUserRepository staff;
    private final DoctorScheduleRepository schedules;
    private final AuditLogger audit;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final jakarta.persistence.EntityManager entityManager;

    public DoctorService(StaffUserRepository staff, DoctorScheduleRepository schedules, AuditLogger audit,
                         org.springframework.jdbc.core.JdbcTemplate jdbc,
                         jakarta.persistence.EntityManager entityManager) {
        this.staff = staff;
        this.schedules = schedules;
        this.audit = audit;
        this.jdbc = jdbc;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public List<DoctorResponse> listDoctors() {
        return staff.findByRoleAndActiveTrueOrderByFullNameAsc(StaffUser.ROLE_DOCTOR).stream()
                .map(DoctorResponse::from)
                .toList();
    }

    /** An active doctor of the current clinic, or 404. */
    @Transactional(readOnly = true)
    public StaffUser requireActiveDoctor(UUID doctorId) {
        return staff.findOneById(doctorId)
                .filter(user -> user.isDoctor() && user.isActive())
                .orElseThrow(() -> new NotFoundException("Doctor not found"));
    }

    @Transactional(readOnly = true)
    public List<SessionDto> getSchedule(UUID doctorId) {
        requireActiveDoctor(doctorId);
        return schedules.findByDoctorIdAndActiveTrueOrderByWeekdayAscStartTimeAsc(doctorId).stream()
                .map(SessionDto::from)
                .toList();
    }

    /** The doctor's sessions on one ISO weekday (1 = Monday). Empty if the doctor does not work that day. */
    @Transactional(readOnly = true)
    public List<SlotGrid.Session> sessionsOn(UUID doctorId, int weekday) {
        return schedules.findByDoctorIdAndWeekdayAndActiveTrueOrderByStartTimeAsc(doctorId, weekday).stream()
                .map(DoctorSchedule::toSession)
                .toList();
    }

    /**
     * Replaces the doctor's whole weekly schedule. Allowed for the clinic
     * owner, and for a doctor changing their own hours. Existing appointments
     * are not touched.
     */
    @Transactional
    public List<SessionDto> replaceSchedule(UUID doctorId, List<SessionDto> sessions, CurrentUser user) {
        boolean allowed = user.isDoctor() && (user.owner() || user.userId().equals(doctorId));
        if (!allowed) {
            throw new AccessDeniedException("Only the clinic owner or the doctor can change working hours");
        }
        requireActiveDoctor(doctorId);
        validate(sessions);

        List<SessionDto> before = getSchedule(doctorId);
        schedules.deleteAllForDoctor(doctorId);
        schedules.saveAllAndFlush(sessions.stream()
                .map(s -> new DoctorSchedule(doctorId, s.weekday(), s.startTime(), s.endTime(), s.slotMinutes()))
                .toList());

        List<SessionDto> after = getSchedule(doctorId);
        audit.record(user.userId(), "DOCTOR_SCHEDULE_REPLACED", "DOCTOR_SCHEDULE", doctorId,
                Map.of("sessions", describe(before)), Map.of("sessions", describe(after)));
        return after;
    }

    /**
     * Sets a doctor's qualification, speciality and medical council registration
     * number. Allowed for the clinic owner, and for a doctor changing their own.
     * A prescription cannot be signed until the registration number is on file.
     */
    @Transactional
    public DoctorResponse updateCredentials(UUID doctorId, CredentialsRequest request, CurrentUser user) {
        boolean allowed = user.isDoctor() && (user.owner() || user.userId().equals(doctorId));
        if (!allowed) {
            throw new AccessDeniedException("Only the clinic owner or the doctor can change these details");
        }
        StaffUser before = requireActiveDoctor(doctorId);
        java.util.Map<String, Object> oldValues = new java.util.LinkedHashMap<>();
        oldValues.put("qualification", before.getQualification());
        oldValues.put("specialization", before.getSpecialization());
        oldValues.put("registrationNo", before.getRegistrationNo());

        jdbc.update("update users set qualification = ?, specialization = ?, registration_no = ? where id = ?",
                blankToNull(request.qualification()), blankToNull(request.specialization()),
                blankToNull(request.registrationNo()), doctorId);
        // The entity is read-only and may be cached in this session; read the row again.
        entityManager.flush();
        entityManager.clear();
        StaffUser after = requireActiveDoctor(doctorId);

        java.util.Map<String, Object> newValues = new java.util.LinkedHashMap<>();
        newValues.put("qualification", after.getQualification());
        newValues.put("specialization", after.getSpecialization());
        newValues.put("registrationNo", after.getRegistrationNo());
        if (!oldValues.equals(newValues)) {
            audit.record(user.userId(), "DOCTOR_CREDENTIALS_UPDATED", "USER", doctorId, oldValues, newValues);
        }
        return DoctorResponse.from(after);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static void validate(List<SessionDto> sessions) {
        for (int i = 0; i < sessions.size(); i++) {
            SessionDto session = sessions.get(i);
            String path = "sessions[" + i + "]";
            if (!session.endTime().isAfter(session.startTime())) {
                throw new InvalidFieldException(path + ".endTime", "End time must be after start time");
            }
            if (session.startTime().getSecond() != 0 || session.endTime().getSecond() != 0) {
                throw new InvalidFieldException(path + ".startTime", "Times must be whole minutes");
            }
            long minutes = java.time.Duration.between(session.startTime(), session.endTime()).toMinutes();
            if (minutes < session.slotMinutes()) {
                throw new InvalidFieldException(path + ".slotMinutes",
                        "The session is shorter than one appointment");
            }
        }
        Map<Integer, List<SlotGrid.Session>> byDay = sessions.stream().collect(Collectors.groupingBy(
                SessionDto::weekday,
                Collectors.mapping(s -> new SlotGrid.Session(s.startTime(), s.endTime(), s.slotMinutes()),
                        Collectors.toCollection(ArrayList::new))));
        byDay.forEach((weekday, daySessions) -> {
            if (SlotGrid.anyOverlap(daySessions)) {
                throw new InvalidFieldException("sessions", "Two sessions on the same day overlap");
            }
        });
    }

    private static List<String> describe(List<SessionDto> sessions) {
        return sessions.stream()
                .sorted(Comparator.comparingInt(SessionDto::weekday).thenComparing(SessionDto::startTime))
                .map(s -> s.weekday() + " " + s.startTime() + "-" + s.endTime() + "/" + s.slotMinutes())
                .toList();
    }

    public record DoctorResponse(UUID id, String fullName, String specialization, String qualification,
                                 String registrationNo) {

        static DoctorResponse from(StaffUser user) {
            return new DoctorResponse(user.getId(), user.getFullName(), user.getSpecialization(),
                    user.getQualification(), user.getRegistrationNo());
        }
    }

    /** What is printed under the doctor's name on a prescription. */
    public record CredentialsRequest(
            @jakarta.validation.constraints.Size(max = 120, message = "Qualification must be at most 120 characters")
            String qualification,
            @jakarta.validation.constraints.Size(max = 120, message = "Speciality must be at most 120 characters")
            String specialization,
            @jakarta.validation.constraints.Size(max = 60, message = "Registration number must be at most 60 characters")
            String registrationNo) {
    }

    /** One working session. {@code weekday} is ISO: 1 = Monday ... 7 = Sunday. */
    public record SessionDto(
            @Min(value = 1, message = "Weekday must be 1 (Monday) to 7 (Sunday)")
            @Max(value = 7, message = "Weekday must be 1 (Monday) to 7 (Sunday)")
            int weekday,

            @NotNull(message = "Start time is required")
            LocalTime startTime,

            @NotNull(message = "End time is required")
            LocalTime endTime,

            @Min(value = 5, message = "Appointment length must be at least 5 minutes")
            @Max(value = 120, message = "Appointment length must be at most 120 minutes")
            int slotMinutes) {

        static SessionDto from(DoctorSchedule schedule) {
            return new SessionDto(schedule.getWeekday(), schedule.getStartTime(), schedule.getEndTime(),
                    schedule.getSlotMinutes());
        }
    }

    public record ScheduleRequest(
            @NotNull(message = "Sessions are required")
            List<@Valid SessionDto> sessions) {
    }
}
