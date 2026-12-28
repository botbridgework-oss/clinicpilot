package com.clinicpilot.notification;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

import com.clinicpilot.config.ClinicPilotProperties;
import com.clinicpilot.notification.provider.DisabledWhatsAppProvider;
import com.clinicpilot.notification.provider.MetaWhatsAppProvider;
import com.clinicpilot.notification.provider.MockWhatsAppProvider;
import com.clinicpilot.notification.provider.Phones;
import com.clinicpilot.notification.provider.WhatsAppProvider;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Chooses the WhatsApp provider from {@code clinicpilot.whatsapp.provider} and wires the dispatcher. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class WhatsAppConfig {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppConfig.class);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(15);

    @Bean
    WhatsAppProvider whatsAppProvider(ClinicPilotProperties properties, ObjectMapper objectMapper) {
        ClinicPilotProperties.WhatsApp settings = properties.whatsapp();
        String choice = settings.provider() == null ? "disabled" : settings.provider().trim().toLowerCase(Locale.ROOT);
        switch (choice) {
            case "", "disabled" -> {
                log.info("WhatsApp is disabled: no messages will be queued or sent");
                return new DisabledWhatsAppProvider();
            }
            case "mock" -> {
                log.warn("WhatsApp is in MOCK mode: messages are simulated and nothing is sent to patients");
                return new MockWhatsAppProvider();
            }
            case "meta" -> {
                requireMetaSettings(settings.meta());
                SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
                requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
                requestFactory.setReadTimeout(READ_TIMEOUT);
                log.info("WhatsApp uses the Meta Cloud API, version {}", settings.meta().apiVersion());
                if (settings.meta().testMode()) {
                    log.warn("WhatsApp is in TEST MODE: every message goes to the test recipient {} and no "
                            + "patient is contacted. Remove WHATSAPP_TEST_RECIPIENT to message patients.",
                            Phones.mask(Phones.toE164(settings.meta().testRecipient())));
                }
                return new MetaWhatsAppProvider(
                        RestClient.builder().requestFactory(requestFactory), settings.meta(), objectMapper);
            }
            default -> throw new IllegalStateException(
                    "clinicpilot.whatsapp.provider must be disabled, mock or meta, not '" + settings.provider() + "'");
        }
    }

    /** Fails at startup, naming what is missing, rather than at the first message. */
    private static void requireMetaSettings(ClinicPilotProperties.Meta meta) {
        List<String> missing = new ArrayList<>();
        if (meta == null || isBlank(meta.apiVersion())) {
            missing.add("WHATSAPP_API_VERSION");
        }
        if (meta == null || isBlank(meta.phoneNumberId())) {
            missing.add("WHATSAPP_PHONE_NUMBER_ID");
        }
        if (meta == null || isBlank(meta.accessToken())) {
            missing.add("WHATSAPP_ACCESS_TOKEN");
        }
        if (meta == null || isBlank(meta.appSecret())) {
            missing.add("WHATSAPP_APP_SECRET");
        }
        if (meta == null || isBlank(meta.webhookVerifyToken())) {
            missing.add("WHATSAPP_WEBHOOK_VERIFY_TOKEN");
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "The Meta WhatsApp provider needs these environment variables: " + String.join(", ", missing));
        }
        if (meta.testMode() && !Phones.digitsOnly(meta.testRecipient()).matches("[1-9][0-9]{7,14}")) {
            // The value is not echoed: it is somebody's phone number.
            throw new IllegalStateException("WHATSAPP_TEST_RECIPIENT must be a phone number with its country code, "
                    + "for example +919812345678");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    @Bean
    NotificationDispatcher notificationDispatcher(NotificationStore store, WhatsAppProvider provider, Clock clock,
                                                  ClinicPilotProperties properties) {
        ClinicPilotProperties.WhatsApp settings = properties.whatsapp();
        return new NotificationDispatcher(store, provider, new RetryPolicy(settings.maxAttempts()), clock,
                settings.batchSize());
    }
}
