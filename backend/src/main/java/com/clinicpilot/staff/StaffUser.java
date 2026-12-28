package com.clinicpilot.staff;

import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.SQLRestriction;

import com.clinicpilot.security.tenant.TenantOwnedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * A read-only view of a clinic's staff member (the {@code users} table),
 * without credentials. Sign-in works on the table directly in AuthService.
 */
@Entity
@Immutable
@Table(name = "users")
@SQLRestriction("deleted_at is null")
public class StaffUser extends TenantOwnedEntity {

    public static final String ROLE_DOCTOR = "DOCTOR";

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(name = "role", nullable = false)
    private String role;

    @Column(name = "specialization")
    private String specialization;

    @Column(name = "qualification")
    private String qualification;

    /** Medical council registration number; printed on prescriptions. */
    @Column(name = "registration_no")
    private String registrationNo;

    @Column(name = "active", nullable = false)
    private boolean active;

    protected StaffUser() {
        // for JPA
    }

    public String getFullName() {
        return fullName;
    }

    public String getRole() {
        return role;
    }

    public String getSpecialization() {
        return specialization;
    }

    public String getQualification() {
        return qualification;
    }

    public String getRegistrationNo() {
        return registrationNo;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isDoctor() {
        return ROLE_DOCTOR.equals(role);
    }
}
