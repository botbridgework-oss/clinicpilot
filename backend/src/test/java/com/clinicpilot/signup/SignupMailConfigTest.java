package com.clinicpilot.signup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class SignupMailConfigTest {

    private static final SignupProperties BREVO =
            new SignupProperties("brevo", "synthetic-key", "sender@example.test", "ClinicPilot");

    private static SignupMailer mailer(SignupProperties settings, String... profiles) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        return new SignupMailConfig().signupMailer(settings, environment);
    }

    @Test
    void registrationIsOpenOnlyWhenCodesCanBeDelivered() {
        assertThat(mailer(new SignupProperties(null, null, null, null)).available()).isFalse();
        assertThat(mailer(new SignupProperties("brevo", "", "", "ClinicPilot")).available()).isFalse();
        assertThat(mailer(BREVO).available()).isTrue();
    }

    @Test
    void codesAreWrittenToTheLogInDemoOnly() {
        SignupProperties toLog = new SignupProperties("log", null, null, null);
        assertThat(mailer(toLog, "demo").available()).isTrue();
        assertThatThrownBy(() -> mailer(toLog, "prod")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void brevoIsSentTheCodeAndARefusalIsReported() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BrevoMailer brevo = new BrevoMailer(builder, BREVO);
        server.expect(requestTo(BrevoMailer.URL)).andExpect(header("api-key", "synthetic-key"))
                .andExpect(jsonPath("$.to[0].email").value("doctor@example.test"))
                .andExpect(jsonPath("$.sender.email").value("sender@example.test"))
                .andExpect(jsonPath("$.textContent").value(org.hamcrest.Matchers.containsString("123456")))
                .andRespond(withStatus(HttpStatus.CREATED));
        brevo.sendCode("doctor@example.test", "123456");
        server.verify();

        server.reset();
        server.expect(requestTo(BrevoMailer.URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThatThrownBy(() -> brevo.sendCode("doctor@example.test", "123456"))
                .isInstanceOf(SignupMailer.MailFailedException.class);
    }
}
