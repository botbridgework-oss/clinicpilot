package com.clinicpilot.signup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;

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

    /** Against a real socket: the mock above cannot show how the request goes over the network. */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void theRequestHasALengthAndTheReasonForARefusalIsLoggedWithoutAddresses(CapturedOutput output) throws Exception {
        AtomicReference<String> length = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            length.set(exchange.getRequestHeaders().getFirst("Content-Length"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] answer = "{\"code\":\"invalid_parameter\",\"message\":\"doctor@example.test is not valid\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
        try {
            SignupProperties untidy = new SignupProperties("brevo", " synthetic-key\n", " \"sender@example.test\" ", "Clinisutra");
            BrevoMailer brevo = new BrevoMailer(RestClient.builder().requestFactory(new SimpleClientHttpRequestFactory()),
                    untidy, "http://127.0.0.1:" + server.getAddress().getPort() + "/");
            assertThatThrownBy(() -> brevo.sendCode("doctor@example.test", "123456"))
                    .isInstanceOf(SignupMailer.MailFailedException.class);
        } finally {
            server.stop(0);
        }
        System.err.println("WIRE length=" + length.get() + " body=" + body.get());
        assertThat(length.get()).isNotNull();
        assertThat(body.get()).contains("\"email\":\"sender@example.test\"");
        assertThat(output.getOut()).contains("HTTP 400").contains("invalid_parameter").contains("is not valid")
                .doesNotContain("doctor@example.test").doesNotContain("123456");
    }
}
