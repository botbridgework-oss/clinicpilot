package com.clinicpilot.staff;

import java.time.LocalTime;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.clinicpilot.security.tenant.TenantOwnedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * One working session of a doctor on one weekday, e.g. Monday 09:00-13:00 in
 * 15-minute appointments. A doctor can have several sessions a day (morning
 * and evening), and each clinic sets its own.
 */
@Entity
@Table(name = "doctor_schedules")
public class DoctorSchedule extends TenantOwnedEntity {

    @Column(name = "doctor_id", nullable = false, updatable = false)
    private UUID doctorId;

    /** ISO weekday: 1 = Monday ... 7 = Sunday. */
    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "weekday", nullable = false)
    private int weekday;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "slot_minutes", nullable = false)
    private int slotMinutes;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    protected DoctorSchedule() {
        // for JPA
    }

    public DoctorSchedule(UUID doctorId, int weekday, LocalTime startTime, LocalTime endTime, int slotMinutes) {
        this.doctorId = doctorId;
        this.weekday = weekday;
        this.startTime = startTime;
        this.endTime = endTime;
        this.slotMinutes = slotMinutes;
    }

    public UUID getDoctorId() {
        return doctorId;
    }

    public int getWeekday() {
        return weekday;
    }

    public LocalTime getStartTime() {
        return startTime;
    }

    public LocalTime getEndTime() {
        return endTime;
    }

    public int getSlotMinutes() {
        return slotMinutes;
    }

    public SlotGrid.Session toSession() {
        return new SlotGrid.Session(startTime, endTime, slotMinutes);
    }
}
