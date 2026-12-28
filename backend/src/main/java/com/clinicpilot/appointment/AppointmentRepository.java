package com.clinicpilot.appointment;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/** Restricted to the current clinic by Hibernate and by row-level security. */
public interface AppointmentRepository
        extends JpaRepository<Appointment, UUID>, JpaSpecificationExecutor<Appointment> {

    @Query("select a from Appointment a join fetch a.patient join fetch a.doctor where a.id = :id")
    Optional<Appointment> findWithDetails(@Param("id") UUID id);

    /**
     * Loads the appointment and locks its row until the transaction ends, so
     * two status changes on the same appointment happen one after the other.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Appointment a where a.id = :id")
    Optional<Appointment> findForUpdate(@Param("id") UUID id);

    @Query("""
            select count(a) > 0 from Appointment a
            where a.patient.id = :patientId and a.doctor.id = :doctorId
              and a.appointmentDate = :date and a.status in :statuses
            """)
    boolean existsForPatient(@Param("patientId") UUID patientId, @Param("doctorId") UUID doctorId,
                             @Param("date") LocalDate date,
                             @Param("statuses") Collection<AppointmentStatus> statuses);

    /** Slot times of the day that are held by an appointment. */
    @Query("""
            select a.slotTime from Appointment a
            where a.doctor.id = :doctorId and a.appointmentDate = :date
              and a.slotTime is not null and a.status not in :released
            """)
    List<LocalTime> findHeldSlots(@Param("doctorId") UUID doctorId, @Param("date") LocalDate date,
                                  @Param("released") Collection<AppointmentStatus> released);

    /** Appointments from earlier days whose patient never arrived, locked for the no-show sweep. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select a from Appointment a
            where a.status = com.clinicpilot.appointment.AppointmentStatus.BOOKED and a.appointmentDate < :today
            order by a.appointmentDate, a.id
            """)
    List<Appointment> findBookedBeforeForUpdate(@Param("today") LocalDate today);

    /** The highest queue token given out for the doctor on the date; 0 if none. */
    @Query("""
            select coalesce(max(a.tokenNumber), 0) from Appointment a
            where a.doctor.id = :doctorId and a.appointmentDate = :date
            """)
    int findMaxToken(@Param("doctorId") UUID doctorId, @Param("date") LocalDate date);
}
