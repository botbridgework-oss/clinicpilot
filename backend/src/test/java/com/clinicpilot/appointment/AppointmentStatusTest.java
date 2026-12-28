package com.clinicpilot.appointment;

import static com.clinicpilot.appointment.AppointmentStatus.BOOKED;
import static com.clinicpilot.appointment.AppointmentStatus.CANCELLED;
import static com.clinicpilot.appointment.AppointmentStatus.CHECKED_IN;
import static com.clinicpilot.appointment.AppointmentStatus.COMPLETED;
import static com.clinicpilot.appointment.AppointmentStatus.IN_CONSULTATION;
import static com.clinicpilot.appointment.AppointmentStatus.NO_SHOW;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** Pure unit test: needs no database. */
class AppointmentStatusTest {

    /** The complete transition table. Anything not listed must be refused. */
    private static final Map<AppointmentStatus, Set<AppointmentStatus>> ALLOWED = Map.of(
            BOOKED, EnumSet.of(CHECKED_IN, CANCELLED, NO_SHOW),
            CHECKED_IN, EnumSet.of(IN_CONSULTATION, COMPLETED, CANCELLED, NO_SHOW),
            IN_CONSULTATION, EnumSet.of(COMPLETED),
            COMPLETED, EnumSet.noneOf(AppointmentStatus.class),
            CANCELLED, EnumSet.noneOf(AppointmentStatus.class),
            NO_SHOW, EnumSet.noneOf(AppointmentStatus.class));

    @Test
    void allowsExactlyTheDocumentedTransitions() {
        for (AppointmentStatus from : AppointmentStatus.values()) {
            for (AppointmentStatus to : AppointmentStatus.values()) {
                assertThat(from.canBecome(to))
                        .as("%s -> %s", from, to)
                        .isEqualTo(ALLOWED.get(from).contains(to));
            }
        }
    }

    @Test
    void finalStatusesCannotChange() {
        assertThat(EnumSet.allOf(AppointmentStatus.class).stream().filter(AppointmentStatus::isFinal))
                .containsExactlyInAnyOrder(COMPLETED, CANCELLED, NO_SHOW);
    }

    @Test
    void aConsultationInProgressCannotBeCancelledOrMarkedNoShow() {
        assertThat(IN_CONSULTATION.canBecome(CANCELLED)).isFalse();
        assertThat(IN_CONSULTATION.canBecome(NO_SHOW)).isFalse();
    }

    @Test
    void liveStatusesHoldAPlaceAndReleasedOnesFreeTheSlot() {
        assertThat(AppointmentStatus.LIVE).containsExactlyInAnyOrder(BOOKED, CHECKED_IN, IN_CONSULTATION);
        assertThat(AppointmentStatus.RELEASES_SLOT).containsExactlyInAnyOrder(CANCELLED, NO_SHOW);
    }
}
