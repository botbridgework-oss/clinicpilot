package com.clinicpilot.config;

import java.util.Map;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Reports how the API is connected to PostgreSQL, under
 * {@code /actuator/health} as {@code databaseAccess}: the server version, the
 * connected user, whether the connection is encrypted, and whether row-level
 * security applies to that user.
 *
 * <p>The last one matters because tenant isolation is backed by row-level
 * security, and PostgreSQL skips it for superusers, for roles with BYPASSRLS
 * and for the owner of a table. Connecting as such a user works, but leaves
 * the application's own clinic filter as the only protection. That is
 * reported in the details; it does not mark the service as down.
 *
 * <p>Read-only: it runs a single SELECT.
 */
@Component
public class DatabaseAccessHealthIndicator implements HealthIndicator {

    private static final String QUERY = """
            select current_setting('server_version')                                   as server_version,
                   current_user                                                        as connected_user,
                   coalesce((select s.ssl from pg_stat_ssl s
                             where s.pid = pg_backend_pid()), false)                   as encrypted,
                   (select r.rolsuper or r.rolbypassrls from pg_roles r
                    where r.rolname = current_user)                                    as bypasses_rls,
                   exists (select 1 from pg_tables t
                           where t.schemaname = 'public'
                             and t.tableowner = current_user)                          as owns_tables
            """;

    private final JdbcTemplate jdbc;

    public DatabaseAccessHealthIndicator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Health health() {
        try {
            Map<String, Object> row = jdbc.queryForMap(QUERY);
            boolean exempt = Boolean.TRUE.equals(row.get("bypasses_rls"))
                    || Boolean.TRUE.equals(row.get("owns_tables"));
            return Health.up()
                    .withDetail("database", "PostgreSQL " + row.get("server_version"))
                    .withDetail("user", row.get("connected_user"))
                    .withDetail("encrypted", row.get("encrypted"))
                    .withDetail("rowLevelSecurity", exempt
                            ? "NOT ENFORCED: this user owns the tables or may bypass row-level security. "
                                    + "Connect the API as a member of clinicpilot_app that owns nothing."
                            : "enforced")
                    .build();
        } catch (RuntimeException e) {
            return Health.down(e).build();
        }
    }
}
