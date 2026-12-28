package com.clinicpilot.common;

import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.clinicpilot.config.ClinicPilotProperties;

/**
 * Validates Indian mobile numbers and normalises them to E.164
 * ({@code +91XXXXXXXXXX}), the form stored in the database.
 *
 * <p>Accepted input: 10 digits, optionally prefixed with {@code +91},
 * {@code 91} or a trunk {@code 0}; spaces, hyphens and brackets are ignored.
 * A real mobile number starts with 6, 7, 8 or 9. Demo and test environments
 * may also allow {@code 00000xxxxx}, a range no real phone uses.
 */
@Component
public class PhoneNumberPolicy {

    public static final String FIELD = "phone";

    private static final Pattern SEPARATORS = Pattern.compile("[\\s\\-()]");
    private static final Pattern REAL_MOBILE = Pattern.compile("[6-9][0-9]{9}");
    private static final Pattern TEST_RANGE = Pattern.compile("00000[0-9]{5}");

    private final boolean allowTestRange;

    @Autowired
    public PhoneNumberPolicy(ClinicPilotProperties properties) {
        this(properties.phone() != null && properties.phone().allowTestRange());
    }

    public PhoneNumberPolicy(boolean allowTestRange) {
        this.allowTestRange = allowTestRange;
    }

    /** Returns the number as {@code +91XXXXXXXXXX}, or throws {@link InvalidFieldException}. */
    public String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidFieldException(FIELD, "Mobile number is required");
        }
        String national = SEPARATORS.matcher(raw.trim()).replaceAll("");
        if (national.startsWith("+91")) {
            national = national.substring(3);
        } else if (national.length() == 12 && national.startsWith("91")) {
            national = national.substring(2);
        } else if (national.length() == 11 && national.startsWith("0")) {
            national = national.substring(1);
        }

        boolean valid = REAL_MOBILE.matcher(national).matches()
                || (allowTestRange && TEST_RANGE.matcher(national).matches());
        if (!valid) {
            throw new InvalidFieldException(FIELD, "Enter a valid 10-digit Indian mobile number");
        }
        return "+91" + national;
    }
}
