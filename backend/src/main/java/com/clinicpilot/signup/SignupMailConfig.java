package com.clinicpilot.signup;

import java.time.Duration;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.clinicpilot.config.DemoMode;

/** Chooses how verification codes are delivered. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SignupProperties.class)
class SignupMailConfig {

    private static final Logger log = LoggerFactory.getLogger(SignupMailConfig.class);

    @Bean
    SignupMailer signupMailer(SignupProperties settings, Environment environment) {
        String provider = settings.emailProvider() == null ? "" : settings.emailProvider().trim().toLowerCase(Locale.ROOT);
        switch (provider) {
            case "", "disabled" -> {
                return new ClosedMailer();
            }
            case "log" -> {
                if (!environment.acceptsProfiles(Profiles.of(DemoMode.DEMO_PROFILE, DemoMode.TEST_PROFILE))) {
                    throw new IllegalStateException("clinicpilot.signup.email-provider=log writes verification codes"
                            + " to the server log and is allowed only with the 'demo' profile");
                }
                return new LogMailer();
            }
            case "brevo" -> {
                if (blank(settings.brevoApiKey()) || blank(settings.senderEmail())) {
                    // The clinics already using the system matter more than new
                    // registrations, so this closes registration, not the application.
                    log.error("Clinic registration is closed: BREVO_API_KEY and SIGNUP_SENDER_EMAIL must both be set");
                    return new ClosedMailer();
                }
                SimpleClientHttpRequestFactory requests = new SimpleClientHttpRequestFactory();
                requests.setConnectTimeout(Duration.ofSeconds(5));
                requests.setReadTimeout(Duration.ofSeconds(10));
                return new BrevoMailer(RestClient.builder().requestFactory(requests), settings);
            }
            default -> throw new IllegalStateException(
                    "clinicpilot.signup.email-provider must be disabled, log or brevo");
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static class ClosedMailer implements SignupMailer {
        @Override
        public boolean available() {
            return false;
        }

        @Override
        public void sendCode(String email, String code) {
            throw new MailFailedException("no email service");
        }

        @Override
        public void sendPasswordCode(String email, String code) {
            throw new MailFailedException("no email service");
        }
    }

    private static class LogMailer implements SignupMailer {
        @Override
        public boolean available() {
            return true;
        }

        @Override
        public void sendCode(String email, String code) {
            log.info("DEMO: clinic registration code for {} is {}", email, code);
        }

        @Override
        public void sendPasswordCode(String email, String code) {
            log.info("DEMO: password reset code for {} is {}", email, code);
        }
    }
}
