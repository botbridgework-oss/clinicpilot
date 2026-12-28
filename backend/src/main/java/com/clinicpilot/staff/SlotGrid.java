package com.clinicpilot.staff;

import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Turns working sessions into appointment start times. Pure functions, no
 * database: a session of 09:00-10:00 in 20-minute slots gives 09:00, 09:20
 * and 09:40. A slot must fit entirely inside its session.
 */
public final class SlotGrid {

    private SlotGrid() {
    }

    public record Session(LocalTime start, LocalTime end, int slotMinutes) {

        /** True if an appointment can start at {@code time} in this session. */
        boolean hasSlotAt(LocalTime time) {
            if (time.getSecond() != 0 || time.getNano() != 0) {
                return false;
            }
            int offset = minuteOfDay(time) - minuteOfDay(start);
            return offset >= 0
                    && offset % slotMinutes == 0
                    && minuteOfDay(time) + slotMinutes <= minuteOfDay(end);
        }

        boolean overlaps(Session other) {
            return start.isBefore(other.end) && other.start.isBefore(end);
        }
    }

    /** All appointment start times of a day, in order, without repeats. */
    public static List<LocalTime> slotTimes(Collection<Session> sessions) {
        TreeSet<LocalTime> times = new TreeSet<>();
        for (Session session : sessions) {
            if (session.slotMinutes() <= 0) {
                continue;
            }
            int end = minuteOfDay(session.end());
            for (int minute = minuteOfDay(session.start());
                 minute + session.slotMinutes() <= end;
                 minute += session.slotMinutes()) {
                times.add(LocalTime.of(minute / 60, minute % 60));
            }
        }
        return List.copyOf(times);
    }

    /** The session in which an appointment can start at {@code time}, if any. */
    public static Optional<Session> sessionFor(LocalTime time, Collection<Session> sessions) {
        return sessions.stream().filter(session -> session.hasSlotAt(time)).findFirst();
    }

    /** True if any two sessions of the same day overlap. */
    public static boolean anyOverlap(List<Session> sessions) {
        for (int i = 0; i < sessions.size(); i++) {
            for (int j = i + 1; j < sessions.size(); j++) {
                if (sessions.get(i).overlaps(sessions.get(j))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int minuteOfDay(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }
}
