package com.clinicpilot.passwordreset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import com.clinicpilot.signup.SignupMailer;
import com.clinicpilot.support.IntegrationTestBase;

/** Forgot password, against the real schema with row-level security on. All people are synthetic. */
class PasswordResetIntegrationTest extends IntegrationTestBase {

    private static final String RESET = "/api/v1/public/password-reset";
    private static final String EMAIL = "alpha@example.test";
    private static final String NEW_PASSWORD = "Synthetic-New-Password-2";

    @MockitoBean
    private SignupMailer mailer;

    @BeforeEach
    void setUp() {
        ownerJdbc.update("delete from password_resets");
        ownerJdbc.update("update users set email = ? where id = ?", EMAIL, DOCTOR_A);
        when(mailer.available()).thenReturn(true);
    }

    private ResultActions send(String path, Map<String, ?> body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private String request(String phone) throws Exception {
        return json(send(RESET, Map.of("phone", phone)).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString()).get("resetId").asText();
    }

    private String emailedCode() {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, timeout(5000)).sendPasswordCode(eq(EMAIL), code.capture());
        return code.getValue();
    }

    private ResultActions complete(String id, String code) throws Exception {
        return send(RESET + "/" + id, Map.of("code", code, "password", NEW_PASSWORD));
    }

    private ResultActions login(String phone, String password) throws Exception {
        return send("/api/v1/auth/login", Map.of("phone", phone, "password", password));
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    private int resets() {
        return ownerJdbc.queryForObject("select count(*) from password_resets", Integer.class);
    }

    @Test
    void theEmailedCodeSetsANewPasswordOnceAndUnlocksTheAccount() throws Exception {
        ownerJdbc.update("update users set failed_login_attempts = 9, locked_until = now() + interval '1 hour' where id = ?", DOCTOR_A);
        String id = request(DOCTOR_A_PHONE);
        String code = emailedCode();

        complete(id, code).andExpect(status().isNoContent());

        login(DOCTOR_A_PHONE, NEW_PASSWORD).andExpect(status().isOk());
        login(DOCTOR_A_PHONE, PASSWORD).andExpect(status().isUnauthorized());
        login(DOCTOR_B_PHONE, PASSWORD).andExpect(status().isOk());
        complete(id, code).andExpect(status().isBadRequest());
        assertThat(ownerJdbc.queryForObject("""
                select count(*) from audit_logs where action = 'PASSWORD_RESET_BY_EMAIL' and entity_id = ? and clinic_id = ?
                """, Integer.class, DOCTOR_A, CLINIC_A)).isEqualTo(1);
        assertThat(ownerJdbc.queryForObject("select code_hash from password_resets", String.class)).doesNotContain(code);
    }

    @Test
    void anUnknownNumberOrOneWithoutAnEmailLooksTheSameAndSendsNothing() throws Exception {
        request("0000000999");
        request(RECEPTIONIST_A_PHONE);
        ownerJdbc.update("update users set active = false where id = ?", DOCTOR_A);
        request(DOCTOR_A_PHONE);

        verify(mailer, after(300).never()).sendPasswordCode(any(), any());
        assertThat(resets()).isZero();
        complete(UUID.randomUUID().toString(), "123456").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("code"));
    }

    @Test
    void fiveWrongCodesEndTheAttempt() throws Exception {
        String id = request(DOCTOR_A_PHONE);
        String code = emailedCode();
        for (int i = 0; i < PasswordResetService.MAX_CODE_ATTEMPTS; i++) {
            complete(id, wrong(code)).andExpect(status().isBadRequest());
        }
        complete(id, code).andExpect(status().isBadRequest());
        login(DOCTOR_A_PHONE, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void anExpiredCodeDoesNotWork() throws Exception {
        String id = request(DOCTOR_A_PHONE);
        String code = emailedCode();
        ownerJdbc.update("update password_resets set code_expires_at = now() - interval '1 second'");
        complete(id, code).andExpect(status().isBadRequest());
        login(DOCTOR_A_PHONE, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void codesPerUserAreLimitedWithoutSayingSo() throws Exception {
        for (int i = 0; i < PasswordResetService.MAX_CODES_PER_USER_PER_HOUR + 2; i++) {
            request(DOCTOR_A_PHONE);
        }
        assertThat(resets()).isEqualTo(PasswordResetService.MAX_CODES_PER_USER_PER_HOUR);
        verify(mailer, after(300).times(PasswordResetService.MAX_CODES_PER_USER_PER_HOUR)).sendPasswordCode(any(), any());
    }

    @Test
    void aShortPasswordIsRefusedAndTheCodeStaysUsable() throws Exception {
        String id = request(DOCTOR_A_PHONE);
        String code = emailedCode();
        send(RESET + "/" + id, Map.of("code", code, "password", "short")).andExpect(status().isBadRequest());
        complete(id, code).andExpect(status().isNoContent());
    }

    @Test
    void withoutAnEmailServiceItSaysSo() throws Exception {
        when(mailer.available()).thenReturn(false);
        send(RESET, Map.of("phone", DOCTOR_A_PHONE)).andExpect(status().isServiceUnavailable());
        verify(mailer, never()).sendPasswordCode(any(), any());
    }
}
