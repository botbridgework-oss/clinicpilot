package com.clinicpilot.notification;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * When to try a failed send again: after 1, 5, 15 and then 30 minutes, until
 * the attempts are used up. Pure logic, no database.
 */
public final class RetryPolicy {

    private static final Duration[] BACKOFF = {
            Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15), Duration.ofMinutes(30)};

    private final int maxAttempts;

    public RetryPolicy(int maxAttempts) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1");
        }
        this.maxAttempts = maxAttempts;
    }

    /**
     * @param attemptsMade attempts so far, including the one that just failed
     * @return when to try again, or empty if the message should be marked failed
     */
    public Optional<Instant> nextAttempt(int attemptsMade, Instant now) {
        if (attemptsMade >= maxAttempts) {
            return Optional.empty();
        }
        int index = Math.min(Math.max(attemptsMade, 1), BACKOFF.length) - 1;
        return Optional.of(now.plus(BACKOFF[index]));
    }

    public int maxAttempts() {
        return maxAttempts;
    }
}
