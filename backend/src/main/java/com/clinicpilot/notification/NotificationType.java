package com.clinicpilot.notification;

public enum NotificationType {
    /** Sent as soon as an appointment is booked. */
    APPOINTMENT_CONFIRMATION,
    /** Sent ahead of the appointment (24 hours by default). */
    APPOINTMENT_REMINDER,
    /** Sent the day before the follow-up date the doctor set. */
    FOLLOW_UP;

    public boolean isAboutAnUpcomingAppointment() {
        return this == APPOINTMENT_CONFIRMATION || this == APPOINTMENT_REMINDER;
    }
}
