package com.clinicpilot.staff;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DoctorScheduleRepository extends JpaRepository<DoctorSchedule, UUID> {

    List<DoctorSchedule> findByDoctorIdAndActiveTrueOrderByWeekdayAscStartTimeAsc(UUID doctorId);

    List<DoctorSchedule> findByDoctorIdAndWeekdayAndActiveTrueOrderByStartTimeAsc(UUID doctorId, int weekday);

    /**
     * Runs immediately as one statement. A plain {@code deleteAll} would be
     * flushed after the new rows are inserted and trip the unique index.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from DoctorSchedule s where s.doctorId = :doctorId")
    void deleteAllForDoctor(@Param("doctorId") UUID doctorId);
}
