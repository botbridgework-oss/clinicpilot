package com.clinicpilot.security.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.clinicpilot.support.IntegrationTestBase;

/**
 * Tests the database backstop on its own: raw SQL through the application's
 * connection pool, with no Hibernate filter and no {@code where clinic_id}
 * helping. If application code ever forgets to scope a query, this is what
 * still keeps clinics apart.
 */
class RowLevelSecurityIntegrationTest extends IntegrationTestBase {

    /** The application's own JdbcTemplate: connects as the restricted API user. */
    @Autowired
    private JdbcTemplate appJdbc;

    @BeforeEach
    void onePatientPerClinic() {
        insertPatient(CLINIC_A, "Alpha Row Synthetic", "+910000000111");
        insertPatient(CLINIC_B, "Beta Row Synthetic", "+910000000211");
    }

    private void insertPatient(UUID clinicId, String name, String phone) {
        ownerJdbc.update("""
                insert into patients (clinic_id, patient_code, full_name, phone, gender)
                values (?, 'P-000001', ?, ?, 'OTHER')
                """, clinicId, name, phone);
    }

    private long countAllPatients() {
        return appJdbc.queryForObject("select count(*) from patients", Long.class);
    }

    @Test
    void unscopedQuerySeesOnlyTheCurrentClinic() {
        assertThat(TenantContext.callAs(CLINIC_A, this::countAllPatients)).isEqualTo(1);
        assertThat(TenantContext.callAs(CLINIC_A, () -> appJdbc.queryForObject(
                "select full_name from patients", String.class))).isEqualTo("Alpha Row Synthetic");

        assertThat(TenantContext.callAs(CLINIC_B, () -> appJdbc.queryForObject(
                "select full_name from patients", String.class))).isEqualTo("Beta Row Synthetic");
    }

    @Test
    void askingForAnotherClinicsRowsExplicitlyReturnsNothing() {
        Long visible = TenantContext.callAs(CLINIC_A, () -> appJdbc.queryForObject(
                "select count(*) from patients where clinic_id = ?", Long.class, CLINIC_B));

        assertThat(visible).isZero();
    }

    @Test
    void withoutAClinicNothingIsVisible() {
        assertThat(countAllPatients()).isZero();
        assertThat(appJdbc.queryForObject("select count(*) from clinics", Long.class)).isZero();
        assertThat(appJdbc.queryForObject("select count(*) from users", Long.class)).isZero();
    }

    @Test
    void aPooledConnectionDoesNotKeepThePreviousClinic() {
        assertThat(TenantContext.callAs(CLINIC_A, this::countAllPatients)).isEqualTo(1);

        // Same pool, no clinic: the earlier setting must not leak.
        assertThat(countAllPatients()).isZero();
    }

    @Test
    void cannotInsertARowForAnotherClinic() {
        assertThatThrownBy(() -> TenantContext.runAs(CLINIC_A, () -> appJdbc.update("""
                insert into patients (clinic_id, patient_code, full_name, phone, gender)
                values (?, 'P-000099', 'Planted Synthetic', '+910000000299', 'OTHER')
                """, CLINIC_B)))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("row-level security");
    }

    @Test
    void updatingOrMovingAnotherClinicsRowsAffectsNothing() {
        int updated = TenantContext.callAs(CLINIC_A, () -> appJdbc.update(
                "update patients set full_name = 'Overwritten' where clinic_id = ?", CLINIC_B));
        assertThat(updated).isZero();

        // A clinic cannot hand its own row to another clinic either.
        assertThatThrownBy(() -> TenantContext.runAs(CLINIC_A, () -> appJdbc.update(
                "update patients set clinic_id = ?", CLINIC_B)))
                .isInstanceOf(DataAccessException.class);

        assertThat(ownerJdbc.queryForObject(
                "select full_name from patients where clinic_id = ?", String.class, CLINIC_B))
                .isEqualTo("Beta Row Synthetic");
    }

    @Test
    void loginLookupFindsOnlyTheClinicIdBeforeAClinicIsKnown() {
        UUID clinicId = appJdbc.queryForObject(
                "select clinic_id from auth_find_user_by_phone(?)", UUID.class, DOCTOR_B_PHONE);

        assertThat(clinicId).isEqualTo(CLINIC_B);
    }

    @Test
    void auditLogCannotBeChangedOrDeletedByTheApplication() {
        ownerJdbc.update("""
                insert into audit_logs (clinic_id, action, entity_type) values (?, 'TEST_EVENT', 'TEST')
                """, CLINIC_A);

        assertThatThrownBy(() -> TenantContext.runAs(CLINIC_A, () -> appJdbc.update(
                "update audit_logs set action = 'REWRITTEN'")))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("permission denied");
        assertThatThrownBy(() -> TenantContext.runAs(CLINIC_A, () -> appJdbc.update("delete from audit_logs")))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("permission denied");
    }
}
