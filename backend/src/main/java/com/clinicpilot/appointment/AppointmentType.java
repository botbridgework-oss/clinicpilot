package com.clinicpilot.appointment;

public enum AppointmentType {
    /** Booked for a date and time slot in the doctor's schedule. */
    SCHEDULED,
    /** Arrived without a booking: created today and placed straight into the queue. */
    WALK_IN
}
