package com.clinicpilot.recall;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/** Restricted to the current clinic by Hibernate and by row-level security. */
public interface PatientRecallRepository extends JpaRepository<PatientRecall, UUID> {

    Optional<PatientRecall> findByAppointmentId(UUID appointmentId);

    /** Locks the row, so two staff acting on the same recall go one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from PatientRecall r where r.id = :id")
    Optional<PatientRecall> findForUpdate(@Param("id") UUID id);
}
