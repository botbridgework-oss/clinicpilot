package com.clinicpilot.staff;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.clinicpilot.staff.SlotGrid.Session;

/** Pure unit test: needs no database. */
class SlotGridTest {

    private static LocalTime t(String time) {
        return LocalTime.parse(time);
    }

    private static Session session(String start, String end, int slotMinutes) {
        return new Session(t(start), t(end), slotMinutes);
    }

    @Test
    void generatesSlotsThatFitInsideTheSession() {
        assertThat(SlotGrid.slotTimes(List.of(session("09:00", "10:00", 20))))
                .containsExactly(t("09:00"), t("09:20"), t("09:40"));
    }

    @Test
    void dropsATrailingPartialSlot() {
        // 09:00-09:50 in 20-minute slots: 09:40 would run to 10:00, past the end.
        assertThat(SlotGrid.slotTimes(List.of(session("09:00", "09:50", 20))))
                .containsExactly(t("09:00"), t("09:20"));
    }

    @Test
    void combinesMorningAndEveningSessionsInOrder() {
        List<LocalTime> slots = SlotGrid.slotTimes(List.of(
                session("17:00", "17:30", 15),
                session("09:00", "09:30", 10)));

        assertThat(slots).containsExactly(
                t("09:00"), t("09:10"), t("09:20"), t("17:00"), t("17:15"));
    }

    @Test
    void sessionEndingAtTheLastMinuteOfTheDayDoesNotWrapPastMidnight() {
        assertThat(SlotGrid.slotTimes(List.of(session("23:00", "23:59", 30))))
                .containsExactly(t("23:00"));
    }

    @Test
    void noSessionsMeansNoSlots() {
        assertThat(SlotGrid.slotTimes(List.of())).isEmpty();
    }

    @Test
    void findsTheSessionForATimeOnTheGrid() {
        List<Session> sessions = List.of(session("09:00", "10:00", 20), session("17:00", "18:00", 15));

        assertThat(SlotGrid.sessionFor(t("09:20"), sessions)).contains(sessions.get(0));
        assertThat(SlotGrid.sessionFor(t("17:45"), sessions)).contains(sessions.get(1));
    }

    @Test
    void rejectsTimesOffTheGridOrOutsideWorkingHours() {
        List<Session> sessions = List.of(session("09:00", "10:00", 20));

        assertThat(SlotGrid.sessionFor(t("09:10"), sessions)).isEmpty();    // between slots
        assertThat(SlotGrid.sessionFor(t("08:40"), sessions)).isEmpty();    // before opening
        assertThat(SlotGrid.sessionFor(t("10:00"), sessions)).isEmpty();    // at closing
        assertThat(SlotGrid.sessionFor(t("14:00"), sessions)).isEmpty();    // closed
        assertThat(SlotGrid.sessionFor(t("09:20:30"), sessions)).isEmpty(); // not a whole minute
    }

    @Test
    void detectsOverlappingSessions() {
        assertThat(SlotGrid.anyOverlap(List.of(session("09:00", "12:00", 15), session("11:30", "13:00", 15))))
                .isTrue();
        // Back-to-back sessions share only an instant and do not overlap.
        assertThat(SlotGrid.anyOverlap(List.of(session("09:00", "12:00", 15), session("12:00", "13:00", 15))))
                .isFalse();
        assertThat(SlotGrid.anyOverlap(List.of(session("09:00", "12:00", 15)))).isFalse();
    }
}
