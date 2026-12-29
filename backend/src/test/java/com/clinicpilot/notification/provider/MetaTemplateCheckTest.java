package com.clinicpilot.notification.provider;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.clinicpilot.config.ClinicPilotProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** How the startup check reads the template list. The answers are made up, in Meta's documented shape. */
class MetaTemplateCheckTest {

    private static final ClinicPilotProperties.Templates TEMPLATES = new ClinicPilotProperties.Templates(
            "appointment_confirmation", "appointment_reminder", "follow_up_reminder", "treatment_check",
                "en");

    private static JsonNode answer(String data) throws Exception {
        return new ObjectMapper().readTree("{\"data\": [" + data + "]}");
    }

    private static String template(String name, String status, String language) {
        return "{\"name\": \"" + name + "\", \"status\": \"" + status + "\", \"language\": \"" + language + "\"}";
    }

    @Test
    void noProblemsWhenAllThreeAreApprovedInTheConfiguredLanguage() throws Exception {
        List<String> problems = MetaTemplateCheck.problems(answer(String.join(",",
                template("appointment_confirmation", "APPROVED", "en"),
                template("appointment_reminder", "APPROVED", "en"),
                template("follow_up_reminder", "APPROVED", "en"),
                template("hello_world", "APPROVED", "en_US"))), TEMPLATES);

        assertThat(problems).isEmpty();
    }

    @Test
    void namesWhatIsMissingPendingOrInAnotherLanguage() throws Exception {
        List<String> problems = MetaTemplateCheck.problems(answer(String.join(",",
                template("appointment_confirmation", "PENDING", "en"),
                template("appointment_reminder", "APPROVED", "en_US"))), TEMPLATES);

        assertThat(problems).hasSize(3);
        assertThat(problems.get(0)).contains("appointment_confirmation", "PENDING");
        assertThat(problems.get(1)).contains("appointment_reminder", "en_US", "WHATSAPP_TEMPLATE_LANGUAGE");
        assertThat(problems.get(2)).contains("follow_up_reminder", "does not exist");
    }

    @Test
    void anEmptyAnswerReportsEveryTemplate() {
        assertThat(MetaTemplateCheck.problems(null, TEMPLATES)).hasSize(3);
    }
}
