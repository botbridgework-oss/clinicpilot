package com.clinicpilot.security.tenant;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.clinicpilot.security.CurrentUser;

/**
 * Confirms that the person a token was issued to still works at that clinic,
 * in the same role. A token lives for an hour; without this, someone switched
 * off a minute after signing in would keep their access until it ran out.
 *
 * <p>A yes is remembered briefly, to avoid a query on every request. A no
 * never is.
 */
@Component
public class MembershipCheck {

    static final Duration REMEMBERED_FOR = Duration.ofSeconds(30);
    private static final int MAX_REMEMBERED = 10_000;

    private final JdbcTemplate jdbc;
    private final Map<CurrentUser, Long> confirmed = new ConcurrentHashMap<>();

    public MembershipCheck(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Call with the user's clinic set as the current tenant. */
    public boolean isMember(CurrentUser user) {
        long now = System.nanoTime();
        Long at = confirmed.get(user);
        if (at != null && now - at < REMEMBERED_FOR.toNanos()) {
            return true;
        }
        boolean member = Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (
                    select 1 from users u join clinics c on c.id = u.clinic_id
                    where u.id = ? and u.clinic_id = ? and u.role = ? and u.is_owner = ?
                      and u.active and u.deleted_at is null
                      and c.status = 'ACTIVE' and c.deleted_at is null)
                """, Boolean.class, user.userId(), user.clinicId(), user.role(), user.owner()));
        if (member) {
            if (confirmed.size() >= MAX_REMEMBERED) {
                confirmed.clear();
            }
            confirmed.put(user, now);
        } else {
            confirmed.remove(user);
        }
        return member;
    }
}
