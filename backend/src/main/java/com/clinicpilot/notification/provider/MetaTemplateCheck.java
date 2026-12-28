package com.clinicpilot.notification.provider;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.clinicpilot.config.ClinicPilotProperties;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * At startup in Meta mode, asks the WhatsApp Business Account which message
 * templates it has and logs whether the three ClinicPilot uses are approved:
 * {@code GET {base}/{version}/{business-account-id}/message_templates}.
 *
 * <p>It only reads and only logs. A problem here never stops the server; a
 * message sent with a template that is not approved fails on its own and
 * shows as Failed in the history. Skipped when no business account id is set.
 */
@Component
public class MetaTemplateCheck {

    private static final Logger log = LoggerFactory.getLogger(MetaTemplateCheck.class);

    private final WhatsAppProvider provider;
    private final ClinicPilotProperties.WhatsApp settings;

    public MetaTemplateCheck(WhatsAppProvider provider, ClinicPilotProperties properties) {
        this.provider = provider;
        this.settings = properties.whatsapp();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void checkAtStartup() {
        ClinicPilotProperties.Meta meta = settings.meta();
        if (!"META".equals(provider.name()) || meta == null || meta.businessAccountId() == null
                || meta.businessAccountId().isBlank()) {
            return;
        }
        try {
            SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
            requestFactory.setConnectTimeout(Duration.ofSeconds(5));
            requestFactory.setReadTimeout(Duration.ofSeconds(10));
            JsonNode answer = RestClient.builder().requestFactory(requestFactory)
                    .baseUrl(meta.apiBaseUrl().replaceAll("/+$", "") + "/" + meta.apiVersion())
                    .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + meta.accessToken())
                    .build()
                    .get()
                    .uri("/{account}/message_templates?fields=name,status,language&limit=250",
                            meta.businessAccountId().trim())
                    .retrieve()
                    .body(JsonNode.class);
            List<String> problems = problems(answer, settings.templates());
            if (problems.isEmpty()) {
                log.info("WhatsApp templates: all three are approved in language '{}'",
                        settings.templates().language());
            } else {
                problems.forEach(problem -> log.warn("WhatsApp templates: {}", problem));
            }
        } catch (RuntimeException e) {
            // The exception text is not logged whole: it can carry the request URL and Meta's answer.
            log.warn("WhatsApp templates could not be checked ({}). Check the access token, the API version "
                    + "and WHATSAPP_BUSINESS_ACCOUNT_ID.", e.getClass().getSimpleName());
        }
    }

    /** One line for each configured template that is not approved in the configured language. */
    static List<String> problems(JsonNode answer, ClinicPilotProperties.Templates templates) {
        List<String> problems = new ArrayList<>();
        Set<String> wanted = new LinkedHashSet<>(
                List.of(templates.confirmation(), templates.reminder(), templates.followUp()));
        for (String name : wanted) {
            String statusInLanguage = null;
            List<String> otherLanguages = new ArrayList<>();
            for (JsonNode template : answer == null ? List.<JsonNode>of() : answer.path("data")) {
                if (!name.equals(template.path("name").asText())) {
                    continue;
                }
                String language = template.path("language").asText("");
                if (templates.language().equals(language)) {
                    statusInLanguage = template.path("status").asText("UNKNOWN");
                } else {
                    otherLanguages.add(language);
                }
            }
            if (statusInLanguage == null && otherLanguages.isEmpty()) {
                problems.add("'" + name + "' does not exist in this WhatsApp Business Account");
            } else if (statusInLanguage == null) {
                problems.add("'" + name + "' exists in language " + otherLanguages + " but not in '"
                        + templates.language() + "'; set WHATSAPP_TEMPLATE_LANGUAGE to match");
            } else if (!"APPROVED".equals(statusInLanguage)) {
                problems.add("'" + name + "' is " + statusInLanguage + ", not APPROVED; messages using it will fail");
            }
        }
        return problems;
    }
}
