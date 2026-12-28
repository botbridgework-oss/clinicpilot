package com.clinicpilot.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Starts the whole application against a throwaway PostgreSQL container with
 * the real Flyway migrations applied, and seeds two synthetic clinics.
 *
 * <p>Two database users are in play, as in production:
 * <ul>
 *   <li>the owner runs the migrations and seeds data; row-level security does
 *       not apply to it;</li>
 *   <li>{@code clinicpilot_api} is what the application connects as; row-level
 *       security applies to it.</li>
 * </ul>
 *
 * <p>All data is synthetic. Phone numbers use the unreachable 00000 range.
 * Requires Docker.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestClockConfig.class)
public abstract class IntegrationTestBase {

    protected static final String PASSWORD = "Synthetic-Test-Password-1";

    protected static final UUID CLINIC_A = UUID.fromString("a0000000-0000-4000-8000-000000000001");
    protected static final UUID CLINIC_B = UUID.fromString("b0000000-0000-4000-8000-000000000001");
    protected static final UUID DOCTOR_A = UUID.fromString("a0000000-0001-4000-8000-000000000001");
    protected static final UUID RECEPTIONIST_A = UUID.fromString("a0000000-0001-4000-8000-000000000002");
    protected static final UUID DOCTOR_B = UUID.fromString("b0000000-0001-4000-8000-000000000001");
    /** A second, non-owner doctor in clinic A. */
    protected static final UUID DOCTOR_A2 = UUID.fromString("a0000000-0001-4000-8000-000000000003");

    protected static final String DOCTOR_A_PHONE = "+910000000101";
    protected static final String RECEPTIONIST_A_PHONE = "+910000000102";
    protected static final String DOCTOR_B_PHONE = "+910000000201";
    protected static final String DOCTOR_A2_PHONE = "+910000000103";

    private static final String API_USER = "clinicpilot_api";
    private static final String API_PASSWORD = "api-test-password";

    /** One container for the whole test run; Testcontainers removes it when the JVM exits. */
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17-alpine")
                    .withDatabaseName("clinicpilot")
                    .withUsername("clinicpilot_owner")
                    .withPassword("owner-test-password")
                    .withInitScript("testdb/roles.sql");

    private static final String PASSWORD_HASH = new BCryptPasswordEncoder(4).encode(PASSWORD);

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void applicationProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> API_USER);
        registry.add("spring.datasource.password", () -> API_PASSWORD);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
        registry.add("clinicpilot.jwt.secret", () -> "synthetic-test-signing-secret-0123456789abcdef");
        registry.add("clinicpilot.phone.allow-test-range", () -> "true");
    }

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    /** Connects as the schema owner: use it only to arrange and inspect data. */
    protected final JdbcTemplate ownerJdbc = new JdbcTemplate(
            new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));

    @BeforeEach
    void seedTwoClinics() {
        ownerJdbc.execute("truncate table clinics cascade");

        insertClinic(CLINIC_A, "Synthetic Clinic A", "Pune", "Maharashtra", "411001", "+910000000100");
        insertClinic(CLINIC_B, "Synthetic Clinic B", "Bengaluru", "Karnataka", "560001", "+910000000200");

        insertUser(DOCTOR_A, CLINIC_A, "Dr. Test Alpha", DOCTOR_A_PHONE, "DOCTOR", true);
        insertUser(RECEPTIONIST_A, CLINIC_A, "Reception Alpha", RECEPTIONIST_A_PHONE, "RECEPTIONIST", false);
        insertUser(DOCTOR_B, CLINIC_B, "Dr. Test Beta", DOCTOR_B_PHONE, "DOCTOR", true);
        insertUser(DOCTOR_A2, CLINIC_A, "Dr. Test Alpha Two", DOCTOR_A2_PHONE, "DOCTOR", false);
    }

    private void insertClinic(UUID id, String name, String city, String state, String pincode, String phone) {
        ownerJdbc.update("""
                insert into clinics (id, name, address_line1, city, state, pincode, phone)
                values (?, ?, '1 Synthetic Street', ?, ?, ?, ?)
                """, id, name, city, state, pincode, phone);
    }

    private void insertUser(UUID id, UUID clinicId, String name, String phone, String role, boolean owner) {
        ownerJdbc.update("""
                insert into users (id, clinic_id, full_name, phone, password_hash, role, is_owner)
                values (?, ?, ?, ?, ?, ?, ?)
                """, id, clinicId, name, phone, PASSWORD_HASH, role, owner);
    }

    /** Signs in through the real login endpoint and returns the access token. */
    protected String tokenFor(String phone) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("phone", phone, "password", PASSWORD));
        String response = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("accessToken").asText();
    }

    protected static String bearer(String token) {
        return "Bearer " + token;
    }

    protected JsonNode json(String content) throws Exception {
        return objectMapper.readTree(content);
    }
}
