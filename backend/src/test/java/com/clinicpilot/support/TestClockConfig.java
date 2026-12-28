package com.clinicpilot.support;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Freezes the application's clock for integration tests, so "today", "now"
 * and "this slot has passed" do not depend on when the tests run.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestClockConfig {

    /** 10:00 in the morning, Indian time. */
    public static final ZonedDateTime NOW =
            ZonedDateTime.of(2027, 3, 15, 10, 0, 0, 0, ZoneId.of("Asia/Kolkata"));

    public static final LocalDate TODAY = NOW.toLocalDate();
    public static final LocalDate TOMORROW = TODAY.plusDays(1);
    public static final LocalDate YESTERDAY = TODAY.minusDays(1);

    @Bean
    @Primary
    Clock testClock() {
        return Clock.fixed(NOW.toInstant(), NOW.getZone());
    }
}
