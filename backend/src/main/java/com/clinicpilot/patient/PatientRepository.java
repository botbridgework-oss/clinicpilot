package com.clinicpilot.patient;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/**
 * Every query here is restricted to the current clinic by Hibernate
 * ({@code @TenantId}) and again by row-level security in the database.
 */
public interface PatientRepository extends JpaRepository<Patient, UUID>, JpaSpecificationExecutor<Patient> {

    /**
     * Use this instead of {@code findById}: it always runs as a query, so the
     * clinic filter is part of the SQL rather than relying on the session cache.
     */
    Optional<Patient> findOneById(UUID id);

    List<Patient> findByPhone(String phone);
}
