package com.clinicpilot.security;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.common.PhoneNumberPolicy;
import com.clinicpilot.config.ClinicPilotProperties;
import com.clinicpilot.security.tenant.TenantContext;

@Service
public class AuthService {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final PasswordEncoder passwordEncoder;
    private final PhoneNumberPolicy phonePolicy;
    private final JwtService jwtService;
    private final ClinicPilotProperties.Login loginSettings;
    /** Compared against when the phone is unknown, so both cases take similar time. */
    private final String dummyHash;

    public AuthService(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                       PasswordEncoder passwordEncoder, PhoneNumberPolicy phonePolicy,
                       JwtService jwtService, ClinicPilotProperties properties) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.passwordEncoder = passwordEncoder;
        this.phonePolicy = phonePolicy;
        this.jwtService = jwtService;
        this.loginSettings = properties.login();
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public LoginResponse login(String rawPhone, String password) {
        String phone;
        try {
            phone = phonePolicy.normalize(rawPhone);
        } catch (InvalidFieldException e) {
            passwordEncoder.matches(password, dummyHash);
            throw new InvalidLoginException();
        }

        // The clinic is not known yet, so this runs without a tenant and can
        // only use the tenant discovery function.
        List<UserRef> refs = jdbc.query(
                "select user_id, clinic_id from auth_find_user_by_phone(?)",
                (rs, n) -> new UserRef(rs.getObject("user_id", UUID.class), rs.getObject("clinic_id", UUID.class)),
                phone);
        if (refs.isEmpty()) {
            passwordEncoder.matches(password, dummyHash);
            throw new InvalidLoginException();
        }
        UserRef ref = refs.get(0);

        // Failed attempts must be saved, so the outcome is returned from the
        // transaction and the exception is thrown only after it commits.
        UserRow authenticated = TenantContext.callAs(ref.clinicId(),
                () -> transactions.execute(status -> authenticate(ref, password)));
        if (authenticated == null) {
            throw new InvalidLoginException();
        }

        JwtService.IssuedToken token = jwtService.issue(
                authenticated.id(), ref.clinicId(), authenticated.role(), authenticated.fullName(),
                authenticated.owner());
        return new LoginResponse(token.value(), "Bearer", token.expiresInSeconds(),
                authenticated.toUserInfo(ref.clinicId()));
    }

    /**
     * Signs in someone who has just proved who they are another way (a clinic
     * owner finishing registration). Call it as the user's clinic.
     */
    public LoginResponse startSession(UUID userId, UUID clinicId) {
        UserRow user = loadUser(userId, false).stream().filter(UserRow::usable).findFirst()
                .orElseThrow(InvalidLoginException::new);
        JwtService.IssuedToken token = jwtService.issue(user.id(), clinicId, user.role(), user.fullName(), user.owner());
        return new LoginResponse(token.value(), "Bearer", token.expiresInSeconds(), user.toUserInfo(clinicId));
    }

    /** The signed-in user's profile. Runs inside the request's tenant. */
    public UserInfo me(CurrentUser currentUser) {
        return loadUser(currentUser.userId(), false).stream()
                .filter(UserRow::usable)
                .findFirst()
                .map(row -> row.toUserInfo(currentUser.clinicId()))
                .orElseThrow(() -> new NotFoundException("User not found"));
    }

    private UserRow authenticate(UserRef ref, String password) {
        List<UserRow> rows = loadUser(ref.userId(), true);
        if (rows.isEmpty()) {
            passwordEncoder.matches(password, dummyHash);
            return null;
        }
        UserRow user = rows.get(0);
        boolean passwordMatches = passwordEncoder.matches(password, user.passwordHash());
        boolean locked = user.lockedUntil() != null && user.lockedUntil().isAfter(Instant.now());

        if (!user.usable() || locked) {
            return null;
        }
        if (!passwordMatches) {
            jdbc.update("""
                    update users
                    set failed_login_attempts = failed_login_attempts + 1,
                        locked_until = case
                            when failed_login_attempts + 1 >= ? then now() + (? * interval '1 second')
                            else locked_until
                        end
                    where id = ?
                    """,
                    loginSettings.maxFailedAttempts(), loginSettings.lockDuration().toSeconds(), user.id());
            return null;
        }
        jdbc.update("""
                update users
                set failed_login_attempts = 0, locked_until = null, last_login_at = now()
                where id = ?
                """, user.id());
        return user;
    }

    private List<UserRow> loadUser(UUID userId, boolean forUpdate) {
        String sql = """
                select u.id, u.full_name, u.password_hash, u.role, u.is_owner, u.active, u.locked_until,
                       c.name as clinic_name, c.status as clinic_status, c.deleted_at as clinic_deleted_at
                from users u
                join clinics c on c.id = u.clinic_id
                where u.id = ? and u.deleted_at is null
                """ + (forUpdate ? " for update of u" : "");
        return jdbc.query(sql, (rs, n) -> {
            Timestamp lockedUntil = rs.getTimestamp("locked_until");
            return new UserRow(
                    rs.getObject("id", UUID.class),
                    rs.getString("full_name"),
                    rs.getString("password_hash"),
                    rs.getString("role"),
                    rs.getBoolean("is_owner"),
                    rs.getBoolean("active"),
                    lockedUntil == null ? null : lockedUntil.toInstant(),
                    rs.getString("clinic_name"),
                    "ACTIVE".equals(rs.getString("clinic_status")) && rs.getTimestamp("clinic_deleted_at") == null);
        }, userId);
    }

    private record UserRef(UUID userId, UUID clinicId) {
    }

    private record UserRow(UUID id, String fullName, String passwordHash, String role, boolean owner,
                           boolean active, Instant lockedUntil, String clinicName, boolean clinicActive) {

        boolean usable() {
            return active && clinicActive;
        }

        UserInfo toUserInfo(UUID clinicId) {
            return new UserInfo(id, fullName, role, owner, clinicId, clinicName);
        }
    }

    public record UserInfo(UUID id, String fullName, String role, boolean owner, UUID clinicId,
                           String clinicName) {
    }

    public record LoginResponse(String accessToken, String tokenType, long expiresInSeconds, UserInfo user) {
    }

    /** Deliberately carries no detail about why the login failed. */
    public static class InvalidLoginException extends RuntimeException {
        public InvalidLoginException() {
            super("Invalid mobile number or password");
        }
    }
}
