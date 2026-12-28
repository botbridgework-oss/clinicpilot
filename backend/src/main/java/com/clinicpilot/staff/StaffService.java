package com.clinicpilot.staff;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.ConflictException;
import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.common.PhoneNumberPolicy;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.security.tenant.TenantContext;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The clinic's staff logins: who can sign in, as what, and whether they
 * still can. Only the clinic owner manages staff. Every statement names the
 * clinic explicitly, in addition to row-level security.
 *
 * <p>Nobody is deleted: a person who leaves is deactivated, so their name
 * stays on the appointments and prescriptions they handled. Passwords are
 * stored only as bcrypt hashes and are never returned or written to the
 * audit log.
 */
@Service
public class StaffService {

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final PhoneNumberPolicy phonePolicy;
    private final AuditLogger audit;

    public StaffService(JdbcTemplate jdbc, PasswordEncoder passwordEncoder, PhoneNumberPolicy phonePolicy,
                        AuditLogger audit) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.phonePolicy = phonePolicy;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<StaffResponse> list(CurrentUser user) {
        requireOwner(user);
        return jdbc.query(SELECT + " where clinic_id = ? and deleted_at is null"
                + " order by is_owner desc, active desc, full_name", StaffService::toResponse, TenantContext.require());
    }

    @Transactional
    public StaffResponse create(CreateStaffRequest request, CurrentUser user) {
        requireOwner(user);
        UUID clinicId = TenantContext.require();
        String phone = phonePolicy.normalize(request.phone());
        boolean doctor = StaffUser.ROLE_DOCTOR.equals(request.role());

        UUID id;
        try {
            id = jdbc.queryForObject("""
                    insert into users (clinic_id, full_name, phone, password_hash, role, is_owner,
                                       qualification, specialization, registration_no)
                    values (?, ?, ?, ?, ?, false, ?, ?, ?)
                    returning id
                    """, UUID.class,
                    clinicId, clean(request.fullName()), phone, passwordEncoder.encode(request.password()),
                    request.role(),
                    doctor ? clean(request.qualification()) : null,
                    doctor ? clean(request.specialization()) : null,
                    doctor ? clean(request.registrationNo()) : null);
        } catch (DuplicateKeyException e) {
            // Mobile numbers are unique across all clinics, because they are the login.
            throw new InvalidFieldException(PhoneNumberPolicy.FIELD, "This mobile number already has a login");
        }

        StaffResponse created = load(clinicId, id);
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("fullName", created.fullName());
        values.put("phone", created.phone());
        values.put("role", created.role());
        audit.record(user.userId(), "STAFF_CREATED", "USER", id, null, values);
        return created;
    }

    /** Stops (or restores) a person's sign-in. The owner's own login cannot be switched off. */
    @Transactional
    public StaffResponse setActive(UUID staffId, boolean active, CurrentUser user) {
        requireOwner(user);
        UUID clinicId = TenantContext.require();
        StaffResponse before = load(clinicId, staffId);
        if (before.owner()) {
            throw new ConflictException("The clinic owner's login cannot be deactivated");
        }
        if (before.active() == active) {
            return before;
        }
        jdbc.update("update users set active = ?, version = version + 1 where clinic_id = ? and id = ?",
                active, clinicId, staffId);
        audit.record(user.userId(), active ? "STAFF_REACTIVATED" : "STAFF_DEACTIVATED", "USER", staffId,
                Map.of("active", before.active()), Map.of("active", active));
        return load(clinicId, staffId);
    }

    /** Sets a new password and clears any lock from failed sign-ins. */
    @Transactional
    public StaffResponse resetPassword(UUID staffId, String password, CurrentUser user) {
        requireOwner(user);
        UUID clinicId = TenantContext.require();
        load(clinicId, staffId);
        jdbc.update("""
                update users
                set password_hash = ?, failed_login_attempts = 0, locked_until = null, version = version + 1
                where clinic_id = ? and id = ?
                """, passwordEncoder.encode(password), clinicId, staffId);
        audit.record(user.userId(), "STAFF_PASSWORD_RESET", "USER", staffId, null, null);
        return load(clinicId, staffId);
    }

    private static void requireOwner(CurrentUser user) {
        if (!(user.isDoctor() && user.owner())) {
            throw new AccessDeniedException("Only the clinic owner can manage staff");
        }
    }

    private StaffResponse load(UUID clinicId, UUID staffId) {
        return jdbc.query(SELECT + " where clinic_id = ? and id = ? and deleted_at is null",
                        StaffService::toResponse, clinicId, staffId)
                .stream().findFirst().orElseThrow(() -> new NotFoundException("Staff member not found"));
    }

    private static final String SELECT = """
            select id, full_name, phone, role, is_owner, active, qualification, specialization,
                   registration_no, last_login_at
            from users
            """;

    private static StaffResponse toResponse(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        Timestamp lastLogin = rs.getTimestamp("last_login_at");
        return new StaffResponse(rs.getObject("id", UUID.class), rs.getString("full_name"), rs.getString("phone"),
                rs.getString("role"), rs.getBoolean("is_owner"), rs.getBoolean("active"),
                rs.getString("qualification"), rs.getString("specialization"), rs.getString("registration_no"),
                lastLogin == null ? null : lastLogin.toInstant());
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim().replaceAll("[ \\t]+", " ");
    }

    public record StaffResponse(UUID id, String fullName, String phone, String role, boolean owner, boolean active,
                                String qualification, String specialization, String registrationNo,
                                Instant lastLoginAt) {
    }

    public record CreateStaffRequest(
            @NotBlank(message = "Name is required")
            @Size(max = 120, message = "Name must be at most 120 characters")
            String fullName,

            @NotBlank(message = "Mobile number is required")
            String phone,

            @NotNull(message = "Role is required")
            @Pattern(regexp = "DOCTOR|RECEPTIONIST", message = "Role must be DOCTOR or RECEPTIONIST")
            String role,

            @NotNull(message = "Password is required")
            @Size(min = 8, max = 72, message = "Password must be 8 to 72 characters")
            String password,

            @Size(max = 120, message = "Qualification must be at most 120 characters")
            String qualification,

            @Size(max = 120, message = "Speciality must be at most 120 characters")
            String specialization,

            @Size(max = 60, message = "Registration number must be at most 60 characters")
            String registrationNo) {
    }

    public record ActiveRequest(@NotNull(message = "Active is required") Boolean active) {
    }

    public record PasswordRequest(
            @NotNull(message = "Password is required")
            @Size(min = 8, max = 72, message = "Password must be 8 to 72 characters")
            String password) {
    }
}
