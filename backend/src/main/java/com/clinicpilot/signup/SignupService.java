package com.clinicpilot.signup;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.ConflictException;
import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.common.PhoneNumberPolicy;
import com.clinicpilot.security.AuthService;
import com.clinicpilot.security.AuthService.LoginResponse;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.security.tenant.TenantContext;
import com.clinicpilot.signup.SignupDtos.Availability;
import com.clinicpilot.signup.SignupDtos.ClinicSetupRequest;
import com.clinicpilot.signup.SignupDtos.StartRequest;
import com.clinicpilot.signup.SignupDtos.Started;
import com.clinicpilot.signup.SignupDtos.Verified;
import com.clinicpilot.staff.DoctorService;
import com.clinicpilot.staff.StaffUser;

/**
 * A doctor registers their own clinic: details, then an emailed code, then the
 * clinic. Until the last step nothing exists but a row in clinic_signups. The
 * last step creates the clinic, its owner and the owner's hours in one
 * transaction, as the new clinic, so row-level security covers it too.
 *
 * <p>The clinic id is chosen by the database and never comes from a request.
 */
@Service
public class SignupService {

    static final int CODE_MINUTES = 10;
    static final int MAX_CODE_ATTEMPTS = 5;
    static final int MAX_CODES_PER_SIGNUP = 5;
    static final int RESEND_SECONDS = 60;
    static final int MAX_SIGNUPS_PER_EMAIL_PER_HOUR = 5;
    /** Across everyone: caps what an attacker can make the email account send. */
    static final int MAX_CODES_PER_HOUR = 60;
    private static final int SETUP_HOURS = 24;
    private static final int ABANDONED_DAYS = 7;

    public static final String SIGNUP_EXPIRED = "SIGNUP_EXPIRED";
    public static final String ACCOUNT_EXISTS = "ACCOUNT_EXISTS";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final PasswordEncoder passwordEncoder;
    private final PhoneNumberPolicy phonePolicy;
    private final SignupMailer mailer;
    private final DoctorService doctors;
    private final AuthService auth;
    private final AuditLogger audit;

    public SignupService(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                         PasswordEncoder passwordEncoder, PhoneNumberPolicy phonePolicy, SignupMailer mailer,
                         DoctorService doctors, AuthService auth, AuditLogger audit) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.passwordEncoder = passwordEncoder;
        this.phonePolicy = phonePolicy;
        this.mailer = mailer;
        this.doctors = doctors;
        this.auth = auth;
        this.audit = audit;
    }

    public Availability availability() {
        return new Availability(mailer.available());
    }

    // -- step 1: the doctor's details ----------------------------------------

    public Started start(StartRequest request) {
        requireOpen();
        if (request.leaveBlank() != null && !request.leaveBlank().isEmpty()) {
            // A bot: look successful and do nothing.
            return new Started(UUID.randomUUID());
        }
        String phone = phonePolicy.normalize(request.phone());
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (!request.password().equals(request.confirmPassword())) {
            throw new InvalidFieldException("confirmPassword", "The passwords do not match");
        }
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            // bcrypt works on 72 bytes; some letters take more than one.
            throw new InvalidFieldException("password", "Password is too long");
        }
        requireNoAccount(phone, email);

        String code = newCode();
        String codeHash = passwordEncoder.encode(code);
        String passwordHash = passwordEncoder.encode(request.password());
        UUID id = transactions.execute(status -> {
            jdbc.update("delete from clinic_signups where completed_at is null"
                    + " and created_at < now() - make_interval(days => ?)", ABANDONED_DAYS);
            requireBelowEmailCap();
            Integer recent = jdbc.queryForObject("""
                    select count(*) from clinic_signups where email = ? and created_at > now() - interval '1 hour'
                    """, Integer.class, email);
            if (recent >= MAX_SIGNUPS_PER_EMAIL_PER_HOUR) {
                throw tooMany("Too many attempts for this email. Please try again in an hour.");
            }
            return jdbc.queryForObject("""
                    insert into clinic_signups (full_name, email, phone, password_hash, code_hash, code_expires_at)
                    values (?, ?, ?, ?, ?, now() + make_interval(mins => ?))
                    returning id
                    """, UUID.class, clean(request.fullName()), email, phone, passwordHash, codeHash, CODE_MINUTES);
        });
        send(email, code);
        return new Started(id);
    }

    // -- step 2: the emailed code --------------------------------------------

    public void resend(UUID id) {
        requireOpen();
        String code = newCode();
        String codeHash = passwordEncoder.encode(code);
        String email = transactions.execute(status -> {
            Pending pending = lock(id);
            if (pending.codesSent() >= MAX_CODES_PER_SIGNUP) {
                throw tooMany("Too many codes were sent. Please start the registration again.");
            }
            if (!pending.resendAllowed()) {
                throw tooMany("Please wait a minute before asking for another code.");
            }
            requireBelowEmailCap();
            jdbc.update("""
                    update clinic_signups
                    set code_hash = ?, code_expires_at = now() + make_interval(mins => ?), code_attempts = 0,
                        codes_sent = codes_sent + 1, last_code_at = now()
                    where id = ?
                    """, codeHash, CODE_MINUTES, id);
            return pending.email();
        });
        send(email, code);
    }

    public Verified verify(UUID id, String code) {
        String setupToken = newToken();
        // A wrong attempt must be saved, so the outcome leaves the transaction
        // as a value and is turned into an error only after the commit.
        String problem = transactions.execute(status -> {
            Pending pending = lock(id);
            if (!pending.codeLive() || pending.codeAttempts() >= MAX_CODE_ATTEMPTS) {
                return "This code has expired. Ask for a new one.";
            }
            if (!passwordEncoder.matches(code, pending.codeHash())) {
                jdbc.update("update clinic_signups set code_attempts = code_attempts + 1 where id = ?", id);
                return "This code is not correct";
            }
            jdbc.update("""
                    update clinic_signups
                    set verified_at = now(), code_hash = null, code_expires_at = null,
                        setup_token_hash = ?, setup_expires_at = now() + make_interval(hours => ?)
                    where id = ?
                    """, sha256(setupToken), SETUP_HOURS, id);
            return null;
        });
        if (problem != null) {
            throw new InvalidFieldException("code", problem);
        }
        return new Verified(setupToken);
    }

    // -- step 3: the clinic --------------------------------------------------

    public LoginResponse createClinic(ClinicSetupRequest request) {
        String clinicPhone = phonePolicy.normalize(request.phone());
        String tokenHash = sha256(request.setupToken());
        List<UUID> found = jdbc.query("select clinic_id from clinic_signups where setup_token_hash = ?",
                (rs, n) -> rs.getObject("clinic_id", UUID.class), tokenHash);
        if (found.isEmpty()) {
            throw expired();
        }
        UUID clinicId = found.get(0);
        return TenantContext.callAs(clinicId, () -> {
            UUID ownerId;
            try {
                ownerId = transactions.execute(status -> create(clinicId, tokenHash, clinicPhone, request));
            } catch (DuplicateKeyException e) {
                // Someone else took the number or the email since it was checked.
                throw new ConflictException(ACCOUNT_EXISTS,
                        "An account with this mobile number or email already exists. Sign in instead.");
            }
            return auth.startSession(ownerId, clinicId);
        });
    }

    private UUID create(UUID clinicId, String tokenHash, String clinicPhone, ClinicSetupRequest request) {
        // The lock makes a double click wait here, then find the row completed.
        Map<String, Object> signup = jdbc.queryForList("""
                select id, full_name, email, phone, password_hash from clinic_signups
                where setup_token_hash = ? and completed_at is null and setup_expires_at > now()
                for update
                """, tokenHash).stream().findFirst().orElseThrow(SignupService::expired);

        jdbc.update("""
                insert into clinics (id, name, speciality, address_line1, city, state, pincode, phone, email,
                                     consultation_fee)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, clinicId, clean(request.name()), clean(request.speciality()), clean(request.address()),
                clean(request.city()), clean(request.state()), request.pincode().trim(), clinicPhone,
                signup.get("email"), request.consultationFee());
        String fullName = (String) signup.get("full_name");
        UUID ownerId = jdbc.queryForObject("""
                insert into users (clinic_id, full_name, phone, email, password_hash, role, is_owner)
                values (?, ?, ?, ?, ?, ?, true)
                returning id
                """, UUID.class, clinicId, fullName, signup.get("phone"), signup.get("email"),
                signup.get("password_hash"), StaffUser.ROLE_DOCTOR);
        CurrentUser owner = new CurrentUser(ownerId, clinicId, StaffUser.ROLE_DOCTOR, fullName, true);

        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", clean(request.name()));
        values.put("speciality", clean(request.speciality()));
        values.put("consultationFee", request.consultationFee());
        values.put("owner", fullName);
        audit.record(ownerId, "CLINIC_REGISTERED", "CLINIC", clinicId, null, values);
        doctors.replaceSchedule(ownerId, request.sessions(), owner);

        jdbc.update("""
                update clinic_signups
                set completed_at = now(), password_hash = null, setup_token_hash = null, setup_expires_at = null
                where id = ?
                """, signup.get("id"));
        return ownerId;
    }

    // -- helpers -------------------------------------------------------------

    private void requireOpen() {
        if (!mailer.available()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "New clinic registration is not open yet.");
        }
    }

    private void requireNoAccount(String phone, String email) {
        jdbc.query("select phone_taken, email_taken from signup_account_exists(?, ?)", rs -> {
            if (rs.getBoolean("phone_taken")) {
                throw new InvalidFieldException(PhoneNumberPolicy.FIELD,
                        "This mobile number already has a login. Sign in instead.");
            }
            if (rs.getBoolean("email_taken")) {
                throw new InvalidFieldException("email", "This email already has an account. Sign in instead.");
            }
        }, phone, email);
    }

    private void requireBelowEmailCap() {
        Integer sent = jdbc.queryForObject("""
                select coalesce(sum(codes_sent), 0) from clinic_signups where last_code_at > now() - interval '1 hour'
                """, Integer.class);
        if (sent >= MAX_CODES_PER_HOUR) {
            throw tooMany("Registration is very busy just now. Please try again later.");
        }
    }

    private Pending lock(UUID id) {
        return jdbc.query("""
                select email, code_hash, code_attempts, codes_sent,
                       code_hash is not null and code_expires_at > now() as code_live,
                       last_code_at <= now() - make_interval(secs => ?) as resend_allowed
                from clinic_signups
                where id = ? and verified_at is null
                for update
                """, (rs, n) -> new Pending(rs.getString("email"), rs.getString("code_hash"),
                        rs.getInt("code_attempts"), rs.getInt("codes_sent"), rs.getBoolean("code_live"),
                        rs.getBoolean("resend_allowed")), RESEND_SECONDS, id)
                .stream().findFirst()
                .orElseThrow(() -> new NotFoundException("This registration was not found. Please start again."));
    }

    private void send(String email, String code) {
        try {
            mailer.sendCode(email, code);
        } catch (SignupMailer.MailFailedException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The verification email could not be sent. Please try again later.");
        }
    }

    private static ConflictException expired() {
        return new ConflictException(SIGNUP_EXPIRED,
                "This registration has expired or is already complete. Sign in, or start again.");
    }

    private static ResponseStatusException tooMany(String message) {
        return new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, message);
    }

    private static String newCode() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String clean(String value) {
        return value.trim().replaceAll("\\s+", " ");
    }

    private record Pending(String email, String codeHash, int codeAttempts, int codesSent, boolean codeLive,
                           boolean resendAllowed) {
    }
}
