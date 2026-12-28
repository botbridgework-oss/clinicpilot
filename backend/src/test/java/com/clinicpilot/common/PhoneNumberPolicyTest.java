package com.clinicpilot.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Pure unit test: needs no database. Numbers are synthetic. */
class PhoneNumberPolicyTest {

    private final PhoneNumberPolicy production = new PhoneNumberPolicy(false);
    private final PhoneNumberPolicy demo = new PhoneNumberPolicy(true);

    @ParameterizedTest
    @ValueSource(strings = {
            "9812345678", "+919812345678", "919812345678", "09812345678",
            "+91 98123 45678", "98123-45678", "(+91) 98123 45678"})
    void normalisesAcceptedFormatsToE164(String input) {
        assertThat(production.normalize(input)).isEqualTo("+919812345678");
    }

    @ParameterizedTest
    @ValueSource(strings = {"6000000000", "7000000000", "8000000000", "9000000000"})
    void acceptsEveryValidLeadingDigit(String input) {
        assertThat(production.normalize(input)).isEqualTo("+91" + input);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "981234567",        // 9 digits
            "98123456789",      // 11 digits, no trunk prefix
            "5812345678",       // mobile numbers do not start with 5
            "1234567890",
            "+19812345678",     // not an Indian number
            "98123abc78",
            "0000000111"})      // test range is off in production
    void rejectsInvalidNumbers(String input) {
        assertThatThrownBy(() -> production.normalize(input))
                .isInstanceOf(InvalidFieldException.class)
                .satisfies(e -> assertThat(((InvalidFieldException) e).getField()).isEqualTo("phone"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void rejectsMissingNumber(String input) {
        assertThatThrownBy(() -> production.normalize(input))
                .isInstanceOf(InvalidFieldException.class)
                .hasMessage("Mobile number is required");
    }

    @Test
    void testRangeIsAcceptedOnlyWhenEnabled() {
        assertThat(demo.normalize("0000000111")).isEqualTo("+910000000111");
        assertThat(demo.normalize("+910000000111")).isEqualTo("+910000000111");
        assertThat(demo.normalize("9812345678")).isEqualTo("+919812345678");
        assertThatThrownBy(() -> demo.normalize("0000100111")).isInstanceOf(InvalidFieldException.class);
    }
}
