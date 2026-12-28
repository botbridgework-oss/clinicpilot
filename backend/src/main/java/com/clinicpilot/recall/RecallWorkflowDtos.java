package com.clinicpilot.recall;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request and response shapes for what staff do about a recall. */
public final class RecallWorkflowDtos {

    private RecallWorkflowDtos() {
    }

    public enum ContactChannel {
        PHONE, WHATSAPP, SMS, IN_PERSON
    }

    public enum ContactOutcome {
        WILL_COME, CALL_BACK, NO_ANSWER, DECLINED, WRONG_NUMBER
    }

    public record ContactRequest(
            @NotNull(message = "Choose how the patient was contacted") ContactChannel channel,
            @NotNull(message = "Choose what came of it") ContactOutcome outcome,
            @Size(max = 500, message = "The note must be at most 500 characters") String note) {
    }

    /** One entry of a patient's contact history. */
    public record ContactResponse(UUID id, ContactChannel channel, ContactOutcome outcome, String note,
                                  String contactedBy, Instant contactedAt) {
    }

    public record SnoozeRequest(@NotNull(message = "Choose the date to snooze until") LocalDate until) {
    }

    public record CompleteRequest(
            @Size(max = 500, message = "The note must be at most 500 characters") String note) {
    }

    /** Where the recall stands after an action. */
    public record RecallState(UUID recallId, String status, LocalDate snoozedUntil, Instant closedAt) {
    }
}
