package com.clinicpilot.recall;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request and response shapes for a consultation's follow-up. */
public final class RecallDtos {

    public static final int MAX_INSTRUCTIONS = 500;
    /** Used when the doctor does not choose: the day before, as the clinic has always done. */
    public static final int DEFAULT_REMINDER_DAYS = 1;

    private RecallDtos() {
    }

    /**
     * A follow-up as entered when a consultation ends.
     *
     * @param reminderDaysBefore 0 (on the date), 1 or 2; null means the default
     */
    public record FollowUpDetails(LocalDate followUpDate, String instructions, Integer reminderDaysBefore) {

        public int reminderDaysOrDefault() {
            return reminderDaysBefore == null ? DEFAULT_REMINDER_DAYS : reminderDaysBefore;
        }
    }

    /** Sets, changes or (with {@code required} false) withdraws a completed consultation's follow-up. */
    public record FollowUpRequest(
            @NotNull(message = "Say whether a follow-up is required") Boolean required,
            LocalDate followUpDate,
            @Size(max = MAX_INSTRUCTIONS, message = "Follow-up instructions must be at most 500 characters")
            String instructions,
            @Min(value = 0, message = "Choose when to remind the patient")
            @Max(value = 2, message = "Choose when to remind the patient")
            Integer reminderDaysBefore) {
    }

    /**
     * @param required false when the consultation has no follow-up; the other fields are then null
     * @param canEdit true for a doctor of the clinic once the visit is completed
     */
    public record FollowUpResponse(
            UUID appointmentId,
            boolean required,
            UUID recallId,
            LocalDate followUpDate,
            String instructions,
            Integer reminderDaysBefore,
            Instant createdAt,
            Instant updatedAt,
            boolean canEdit) {
    }
}
