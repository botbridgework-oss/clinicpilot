package com.clinicpilot.security.tenant;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Tags every connection handed out by the pool with the current clinic, by
 * setting the PostgreSQL session variable {@code app.clinic_id}. The
 * row-level security policies created in V1 read that variable, so the
 * database refuses rows of any other clinic even if a query forgets to filter.
 *
 * <p>The variable is overwritten on every checkout, including with an empty
 * value when no clinic is set, so a pooled connection can never carry the
 * previous request's clinic into the next one.
 */
public class TenantAwareDataSource extends DelegatingDataSource {

    private static final String SET_CLINIC = "select set_config('app.clinic_id', ?, false)";

    public TenantAwareDataSource(DataSource target) {
        super(target);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return tag(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return tag(super.getConnection(username, password));
    }

    private Connection tag(Connection connection) throws SQLException {
        String clinicId = TenantContext.current().map(Object::toString).orElse("");
        try (PreparedStatement statement = connection.prepareStatement(SET_CLINIC)) {
            statement.setString(1, clinicId);
            statement.execute();
        } catch (SQLException | RuntimeException e) {
            // Never hand out a connection whose clinic is unknown.
            try {
                connection.close();
            } catch (SQLException closeFailure) {
                e.addSuppressed(closeFailure);
            }
            throw e;
        }
        return connection;
    }
}
