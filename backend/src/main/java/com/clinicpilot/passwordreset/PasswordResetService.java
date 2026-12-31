package com.clinicpilot.passwordreset;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.common.PhoneNumberPolicy;
import com.clinicpilot.security.tenant.TenantContext;
import com.clinicpilot.signup.SignupMailer;

import jakarta.annotation.PreDestroy;

/**
 * A user who cannot sign in gets a code at the email address already on their
 * account, and sets a new password with it.
 *
 * <p>The caller is never told whether a mobile number has a login, has an email
 * address, or has asked too often: all of these look like success. Emails go
 * out in the background so the time taken does not tell either.
 */
@Service
public class PasswordResetService {

    static final int CODE_MINUTES = 10;
    static final int MAX_CODE_ATTEMPTS = 5;
    static final int MAX_CODES_PER_USER_PER_HOUR = 3;
    /** Across everyone: caps what an attacker can make the email account send. */
    static final int MAX_CODES_PER_HOUR = 30;
    private static final int KEEP_DAYS = 7;

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final PasswordEncoder passwordEncoder;
    private final PhoneNumberPolicy phonePolicy;
    private final SignupMailer mailer;
    private final AuditLogger audit;
    private final ThreadPoolExecutor outbox =
            new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(MAX_CODES_PER_HOUR));

    public PasswordResetService(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                                PasswordEncoder passwordEncoder, PhoneNumberPolicy phonePolicy, SignupMailer mailer,
                                AuditLogger audit) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.passwordEncoder = passwordEncoder;
        this.phonePolicy = phonePolicy;
        this.mailer = mailer;
        this.audit = audit;
    }

    /** Emails a code if the number has a usable login with an email address. */
    public UUID request(String rawPhone) {
        if (!mailer.available()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Passwords cannot be reset by email at the moment. Please contact us.");
        }
        String phone = phonePolicy.normalize(rawPhone);
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        String codeHash = passwordEncoder.encode(code);

        // The clinic is not known yet, so this can only use the discovery function.
        List<Account> accounts = jdbc.query("select user_id, clinic_id from auth_find_user_by_phone(?)",
                (rs, n) -> new Account(rs.getObject("user_id", UUID.class), rs.getObject("clinic_id", UUID.class)),
                phone);
        if (accounts.isEmpty()) {
            return UUID.randomUUID();
        }
        Account account = accounts.get(0);
        String email = TenantContext.callAs(account.clinicId(), () -> transactions.execute(status -> jdbc.queryForList("""
                select u.email from users u join clinics c on c.id = u.clinic_id
                where u.id = ? and u.email is not null and u.active and u.deleted_at is null
                  and c.status = 'ACTIVE' and c.deleted_at is null
                """, String.class, account.userId()).stream().findFirst().orElse(null)));
        if (email == null || email.isBlank()) {
            return UUID.randomUUID();
        }
        UUID id = transactions.execute(status -> {
            jdbc.update("delete from password_resets where created_at < now() - make_interval(days => ?)", KEEP_DAYS);
            if (recent("user_id = ?", account.userId()) >= MAX_CODES_PER_USER_PER_HOUR) {
                return null;
            }
            if (recent("true") >= MAX_CODES_PER_HOUR) {
                log.warn("Password reset codes are paused: {} were sent in the last hour", MAX_CODES_PER_HOUR);
                return null;
            }
            return jdbc.queryForObject("""
                    insert into password_resets (clinic_id, user_id, code_hash, code_expires_at)
                    values (?, ?, ?, now() + make_interval(mins => ?))
                    returning id
                    """, UUID.class, account.clinicId(), account.userId(), codeHash, CODE_MINUTES);
        });
        if (id == null) {
            return UUID.randomUUID();
        }
        send(email, code);
        return id;
    }

    /** Sets the new password, and clears any lock from failed sign-ins. */
    public void complete(UUID id, String code, String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            // bcrypt works on 72 bytes; some letters take more than one.
            throw new InvalidFieldException("password", "Password is too long");
        }
        List<UUID> clinics = jdbc.queryForList("select clinic_id from password_resets where id = ?", UUID.class, id);
        // A wrong attempt must be saved, so the outcome leaves the transaction
        // as a value and is turned into an error only after the commit.
        boolean changed = !clinics.isEmpty() && TenantContext.callAs(clinics.get(0),
                () -> transactions.execute(status -> change(id, code, password)));
        if (!changed) {
            throw new InvalidFieldException("code", "This code is not correct or has expired");
        }
    }

    private boolean change(UUID id, String code, String password) {
        List<Reset> live = jdbc.query("""
                select user_id, code_hash from password_resets
                where id = ? and closed_at is null and code_expires_at > now() and code_attempts < ?
                for update
                """, (rs, n) -> new Reset(rs.getObject("user_id", UUID.class), rs.getString("code_hash")),
                id, MAX_CODE_ATTEMPTS);
        if (live.isEmpty()) {
            return false;
        }
        Reset reset = live.get(0);
        if (!passwordEncoder.matches(code, reset.codeHash())) {
            jdbc.update("update password_resets set code_attempts = code_attempts + 1 where id = ?", id);
            return false;
        }
        int updated = jdbc.update("""
                update users
                set password_hash = ?, failed_login_attempts = 0, locked_until = null, version = version + 1
                where id = ? and clinic_id = ? and active and deleted_at is null
                """, passwordEncoder.encode(password), reset.userId(), TenantContext.require());
        // Any other code sent to this user stops working too.
        jdbc.update("update password_resets set closed_at = now() where user_id = ? and closed_at is null", reset.userId());
        if (updated == 0) {
            return false;
        }
        audit.record(reset.userId(), "PASSWORD_RESET_BY_EMAIL", "USER", reset.userId(), null, null);
        return true;
    }

    private int recent(String condition, Object... args) {
        return jdbc.queryForObject("select count(*) from password_resets where created_at > now() - interval '1 hour' and "
                + condition, Integer.class, args);
    }

    private void send(String email, String code) {
        try {
            outbox.execute(() -> {
                try {
                    mailer.sendPasswordCode(email, code);
                } catch (RuntimeException e) {
                    log.error("A password reset email could not be sent: {}", e.getMessage());
                }
            });
        } catch (RejectedExecutionException e) {
            log.error("A password reset email was dropped: too many are waiting");
        }
    }

    @PreDestroy
    void close() {
        outbox.shutdown();
    }

    private record Account(UUID userId, UUID clinicId) {
    }

    private record Reset(UUID userId, String codeHash) {
    }
}
