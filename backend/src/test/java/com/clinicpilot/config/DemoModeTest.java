package com.clinicpilot.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.LocalTime;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** Production must never run on demo-only settings. Pure unit test: no database. */
class DemoModeTest {

    private static ClinicPilotProperties settings(String whatsappProvider, boolean allowTestPhones) {
        return new ClinicPilotProperties(
                null,
                new ClinicPilotProperties.Phone(allowTestPhones),
                null,
                new ClinicPilotProperties.WhatsApp(whatsappProvider, Duration.ofHours(24), LocalTime.of(10, 0), 4, 20,
                        Duration.ofMinutes(10), null, null));
    }

    private static MockEnvironment profiles(String... active) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(active);
        return environment;
    }

    @Test
    void productionStartsWithRealOrDisabledMessagingAndRealPhoneNumbers() {
        for (String provider : new String[] {"disabled", "meta", "", null}) {
            DemoMode mode = new DemoMode(profiles(), settings(provider, false));
            assertThat(mode.isDemo()).isFalse();
        }
    }

    @Test
    void productionRefusesToStartWithTheMockWhatsAppProvider() {
        for (String provider : new String[] {"mock", "MOCK", " Mock "}) {
            assertThatThrownBy(() -> new DemoMode(profiles(), settings(provider, false)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("mock WhatsApp provider")
                    .hasMessageContaining("outside demo mode");
        }
    }

    @Test
    void productionRefusesToStartAcceptingTheTestPhoneRange() {
        assertThatThrownBy(() -> new DemoMode(profiles(), settings("meta", true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("test phone range");
    }

    @Test
    void bothViolationsAreNamedTogether() {
        assertThatThrownBy(() -> new DemoMode(profiles("production"), settings("mock", true)))
                .hasMessageContaining("mock WhatsApp provider")
                .hasMessageContaining("test phone range");
    }

    @Test
    void theDemoProfileAllowsBothAndReportsDemoMode() {
        DemoMode mode = new DemoMode(profiles("demo"), settings("mock", true));

        assertThat(mode.isDemo()).isTrue();
    }

    @Test
    void theTestProfileAllowsThemButIsNotDemoMode() {
        assertThatCode(() -> new DemoMode(profiles("test"), settings("mock", true))).doesNotThrowAnyException();
        assertThat(new DemoMode(profiles("test"), settings("mock", true)).isDemo()).isFalse();
    }

    @Test
    void aDemoSystemCanStillUseRealSettings() {
        assertThat(new DemoMode(profiles("demo"), settings("disabled", false)).isDemo()).isTrue();
    }
}
