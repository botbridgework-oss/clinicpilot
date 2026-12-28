package com.clinicpilot.appointment;

/** How an appointment came to be booked. */
public enum BookingSource {
    /** By staff, whether at the desk or on the phone. Also walk-ins. */
    RECEPTION,
    /** By the patient, starting from the clinic's QR code. */
    QR,
    /** By the patient, from the booking link itself. */
    DIRECT_LINK
}
