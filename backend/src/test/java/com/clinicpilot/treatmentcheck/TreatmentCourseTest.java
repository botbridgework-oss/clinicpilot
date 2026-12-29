package com.clinicpilot.treatmentcheck;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class TreatmentCourseTest {

    @ParameterizedTest
    @CsvSource({"5 days,5", "5days,5", "1 day,1", "For 7 Days,7", "1 week,7", "2 weeks,14", "5-7 days,7", "10-day course,10",
            "3 d,3"})
    void readsHowDoctorsWriteShortCourses(String typed, int days) {
        assertThat(TreatmentCourse.days(Arrays.asList(typed))).hasValue(days);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1 month", "15 days", "3 weeks", "0 days", "as needed", "until finished", "5", "1000 days"})
    void leavesLongAndUnclearOnesAlone(String typed) {
        assertThat(TreatmentCourse.days(Arrays.asList(typed))).isEmpty();
    }

    @Test
    void takesTheLongestShortCourse() {
        assertThat(TreatmentCourse.days(Arrays.asList("3 days", null, "5 days", "3 months"))).hasValue(5);
    }
}
