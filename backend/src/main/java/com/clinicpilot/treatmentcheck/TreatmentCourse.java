package com.clinicpilot.treatmentcheck;

import java.util.Collection;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How long a prescription's short course of medicine lasts, read from the
 * durations as the doctor typed them ("5 days", "1 week", "5-7 days").
 */
final class TreatmentCourse {

    /** Longer courses are ongoing treatment, where "are you better now?" makes no sense. */
    static final int MAX_DAYS = 14;

    private static final Pattern LENGTH = Pattern.compile(
            "(?<!\\d)(\\d{1,3})\\s*-?\\s*(days?|d|weeks?|wks?)\\b", Pattern.CASE_INSENSITIVE);

    private TreatmentCourse() {
    }

    /**
     * The longest course of {@value #MAX_DAYS} days or less. Empty when there
     * is none: nothing is guessed from a duration that cannot be read.
     */
    static OptionalInt days(Collection<String> durations) {
        return durations.stream().mapToInt(TreatmentCourse::days)
                .filter(days -> days >= 1 && days <= MAX_DAYS).max();
    }

    private static int days(String duration) {
        int longest = 0;
        Matcher matcher = LENGTH.matcher(duration == null ? "" : duration);
        while (matcher.find()) {
            int count = Integer.parseInt(matcher.group(1));
            longest = Math.max(longest, matcher.group(2).toLowerCase().startsWith("w") ? count * 7 : count);
        }
        return longest;
    }
}
