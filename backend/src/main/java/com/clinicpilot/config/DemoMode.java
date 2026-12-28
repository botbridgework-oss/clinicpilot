package com.clinicpilot.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Keeps everything that is not real out of production.
 *
 * <p>Two settings exist only so the product can be shown and tested without
 * touching the outside world: the mock WhatsApp provider, and accepting the
 * unreachable {@code 00000xxxxx} phone range. Both are allowed only when the
 * {@code demo} profile (or the automated-test profile) is active. If either
 * is switched on without it, the application refuses to start, rather than
 * quietly running a clinic on simulated messaging.
 *
 * <p>The synthetic demo clinics are covered separately: their migration is
 * only on Flyway's path in the demo profile.
 */
@Component
public class DemoMode {

    public static final String DEMO_PROFILE = "demo";
    /** Used by the automated tests, which need synthetic phone numbers and the mock provider. */
    public static final String TEST_PROFILE = "test";

    private final boolean demo;

    public DemoMode(Environment environment, ClinicPilotProperties properties) {
        List<String> profiles = List.of(environment.getActiveProfiles());
        this.demo = profiles.contains(DEMO_PROFILE);
        boolean allowed = demo || profiles.contains(TEST_PROFILE);

        List<String> violations = new ArrayList<>();
        ClinicPilotProperties.WhatsApp whatsapp = properties.whatsapp();
        if (whatsapp != null && whatsapp.provider() != null
                && "mock".equals(whatsapp.provider().trim().toLowerCase(Locale.ROOT))) {
            violations.add("the mock WhatsApp provider (clinicpilot.whatsapp.provider=mock)");
        }
        if (properties.phone() != null && properties.phone().allowTestRange()) {
            violations.add("the test phone range (clinicpilot.phone.allow-test-range=true)");
        }
        if (!allowed && !violations.isEmpty()) {
            throw new IllegalStateException("Demo-only settings are switched on outside demo mode: "
                    + String.join(" and ", violations)
                    + ". Remove them, or start with the 'demo' profile if this is a demonstration system.");
        }
    }

    /** True when this is a demonstration system with synthetic clinics and simulated messaging. */
    public boolean isDemo() {
        return demo;
    }
}
