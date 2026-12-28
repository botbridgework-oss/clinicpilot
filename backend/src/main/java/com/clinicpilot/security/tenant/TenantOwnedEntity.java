package com.clinicpilot.security.tenant;

import java.util.UUID;

import org.hibernate.annotations.TenantId;

import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;

/**
 * Base class for every entity that belongs to a clinic (all tables except
 * {@code clinics}). Hibernate fills {@code clinicId} from the current tenant
 * on insert and filters on it for every read, update and delete. There is no
 * setter on purpose: application code cannot move a row to another clinic.
 */
@MappedSuperclass
public abstract class TenantOwnedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @TenantId
    @Column(name = "clinic_id", nullable = false, updatable = false)
    private UUID clinicId;

    public UUID getId() {
        return id;
    }

    public UUID getClinicId() {
        return clinicId;
    }
}
