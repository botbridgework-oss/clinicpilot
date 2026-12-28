package com.clinicpilot.prescription;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/** Restricted to the current clinic by Hibernate and by row-level security. */
public interface PrescriptionRepository extends JpaRepository<Prescription, UUID> {

    @Query("select p from Prescription p join fetch p.patient join fetch p.doctor where p.id = :id")
    Optional<Prescription> findWithDetails(@Param("id") UUID id);

    /** Locks the row so two saves, or a save and a signature, cannot interleave. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Prescription p where p.id = :id")
    Optional<Prescription> findForUpdate(@Param("id") UUID id);

    @Query("select p from Prescription p join fetch p.patient join fetch p.doctor where p.appointmentId = :appointmentId")
    Optional<Prescription> findByAppointment(@Param("appointmentId") UUID appointmentId);

    /** A patient's prescriptions, newest first. */
    @Query("""
            select p from Prescription p join fetch p.doctor
            where p.patient.id = :patientId
            order by p.createdAt desc
            """)
    List<Prescription> findHistory(@Param("patientId") UUID patientId);
}
