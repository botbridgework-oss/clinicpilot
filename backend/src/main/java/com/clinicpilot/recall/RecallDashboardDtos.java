package com.clinicpilot.recall;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.clinicpilot.recall.RecallWorkflowDtos.ContactOutcome;

/** Response shapes of the patient recall dashboard. Read-only. */
public final class RecallDashboardDtos {

    private RecallDashboardDtos() {
    }

    /**
     * Where a patient stands on their follow-up. Worked out when read, from
     * the recall and the patient's appointments; nothing is stored.
     */
    public enum FollowUpStatus {
        /** Has visited the clinic, but no follow-up date was ever given. */
        NO_FOLLOW_UP,
        /** The follow-up date has passed and the patient has neither come back nor booked. */
        OVERDUE,
        DUE_TODAY,
        /** The follow-up date is still ahead. */
        UPCOMING,
        /** Staff put the recall aside until a later date. */
        SNOOZED,
        /** The patient has an appointment booked after the visit that asked for the follow-up. */
        BOOKED,
        /** The patient came back after the visit that asked for the follow-up, or staff marked it completed. */
        COMPLETED
    }

    /** The category pills. {@code ALL} applies no category. */
    public enum Category {
        ALL, WITH_FOLLOW_UP, NO_FOLLOW_UP, OVERDUE, DUE_TODAY, UPCOMING, SNOOZED, BOOKED, COMPLETED, DO_NOT_CONTACT
    }

    /** The five figures above the table. They follow the clinic, date range, doctor and search, not the category. */
    public record Summary(long withFollowUp, long withoutFollowUpDate, long overdue, long futureFollowUps,
                          long doNotContact) {
    }

    /**
     * One patient.
     *
     * @param appointmentId the visit that asked for the follow-up; null without one
     * @param daysOverdue days since the follow-up date for an overdue patient, otherwise 0
     * @param doNotContact true when the patient has not agreed to WhatsApp messages
     * @param reminderStatus the state of the recall's WhatsApp reminder in the message history
     *                       (PENDING, SENT, DELIVERED, READ, FAILED, CANCELLED...); null if none was queued
     * @param closedByStaff true when staff marked the recall completed, rather than the patient coming back
     * @param lastContactAt when staff last recorded a contact about this recall; null if never
     * @param reminderScheduledAt when that reminder is, or was, due to go out
     */
    public record Row(
            UUID patientId,
            String patientName,
            String patientCode,
            String phone,
            UUID doctorId,
            String doctorName,
            LocalDate lastVisit,
            UUID recallId,
            UUID appointmentId,
            LocalDate followUpDate,
            String instructions,
            Integer reminderDaysBefore,
            int daysOverdue,
            FollowUpStatus status,
            boolean doNotContact,
            String reminderStatus,
            Instant reminderScheduledAt,
            Instant reminderSentAt,
            LocalDate snoozedUntil,
            boolean closedByStaff,
            Instant lastContactAt,
            ContactOutcome lastContactOutcome,
            int contactCount) {
    }

    public record Dashboard(Summary summary, List<Row> items, int page, int size, long totalItems, int totalPages) {
    }
}
