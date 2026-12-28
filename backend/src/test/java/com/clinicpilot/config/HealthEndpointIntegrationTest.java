package com.clinicpilot.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;

import com.clinicpilot.support.IntegrationTestBase;

class HealthEndpointIntegrationTest extends IntegrationTestBase {

    @Autowired
    private DatabaseAccessHealthIndicator databaseAccess;

    @Test
    void healthIsPublicAndHidesDetailsByDefault() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void otherActuatorEndpointsAreNotOpen() throws Exception {
        mockMvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void reportsThatRowLevelSecurityAppliesToTheApiUser() {
        Health health = databaseAccess.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails())
                .containsEntry("user", "clinicpilot_api")
                .containsEntry("rowLevelSecurity", "enforced");
    }
}
