package com.clinicpilot.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The application's notion of "now" and "today". V1 serves clinics in India
 * only, so the calendar date is the Indian one. Injected rather than read
 * statically so tests can fix the time.
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    public static final ZoneId CLINIC_ZONE = ZoneId.of("Asia/Kolkata");

    @Bean
    Clock clock() {
        return Clock.system(CLINIC_ZONE);
    }
}
