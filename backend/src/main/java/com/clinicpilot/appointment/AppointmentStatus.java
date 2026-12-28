package com.clinicpilot.appointment;

import java.util.EnumSet;
import java.util.Set;

/**
 * The life of an appointment:
 *
 * <pre>
 * BOOKED ──check-in──▶ CHECKED_IN ──start──▶ IN_CONSULTATION ──complete──▶ COMPLETED
 *    │                     │   └────────────complete───────────────────────▶ COMPLETED
 *    ├──cancel──▶ CANCELLED ◀──cancel──┘
 *    └──no-show─▶ NO_SHOW  ◀──no-show──┘   (left before being seen)
 * </pre>
 *
 * COMPLETED, CANCELLED and NO_SHOW are final.
 */
public enum AppointmentStatus {
    BOOKED,
    CHECKED_IN,
    IN_CONSULTATION,
    COMPLETED,
    CANCELLED,
    NO_SHOW;

    /** Statuses that still hold the patient's place: a slot, or a spot in the queue. */
    public static final Set<AppointmentStatus> LIVE = EnumSet.of(BOOKED, CHECKED_IN, IN_CONSULTATION);

    /** Statuses that free the time slot for someone else. */
    public static final Set<AppointmentStatus> RELEASES_SLOT = EnumSet.of(CANCELLED, NO_SHOW);

    public boolean canBecome(AppointmentStatus next) {
        return switch (this) {
            case BOOKED -> next == CHECKED_IN || next == CANCELLED || next == NO_SHOW;
            case CHECKED_IN -> next == IN_CONSULTATION || next == COMPLETED || next == CANCELLED || next == NO_SHOW;
            case IN_CONSULTATION -> next == COMPLETED;
            case COMPLETED, CANCELLED, NO_SHOW -> false;
        };
    }

    public boolean isFinal() {
        return this == COMPLETED || this == CANCELLED || this == NO_SHOW;
    }
}
