package com.clinicpilot.config;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

import com.clinicpilot.security.JwtService;
import com.clinicpilot.security.tenant.MembershipCheck;
import com.clinicpilot.security.tenant.TenantContextFilter;
import com.nimbusds.jose.jwk.source.ImmutableSecret;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
public class SecurityConfig {

    private static final int MIN_SECRET_BYTES = 32;

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, MembershipCheck membership) throws Exception {
        http
                // Stateless bearer tokens: no session and no cookie to protect with CSRF.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        // Called by Meta; authenticated by its signature, not a token.
                        .requestMatchers("/api/v1/webhooks/whatsapp").permitAll()
                        // The form behind a clinic's QR code; the token in the path is the key.
                        .requestMatchers("/api/v1/public/registration/**").permitAll()
                        // Online booking: the clinic's link, and the patient's private link to one booking.
                        .requestMatchers("/api/v1/public/booking/**", "/api/v1/public/bookings/**").permitAll()
                        // Find a doctor, and each doctor's page: only clinics that chose to be listed.
                        .requestMatchers(HttpMethod.GET, "/api/v1/public/doctors", "/api/v1/public/doctors/*").permitAll()
                        // A doctor registering a new clinic has no login yet.
                        .requestMatchers("/api/v1/public/signup", "/api/v1/public/signup/**").permitAll()
                        // Someone who forgot their password cannot sign in; the emailed code is the key.
                        .requestMatchers(HttpMethod.POST, "/api/v1/public/password-reset", "/api/v1/public/password-reset/*").permitAll()
                        // How the patient feels after treatment; the token in the path is the key.
                        .requestMatchers("/api/v1/public/treatment-checks/*").permitAll()
                        .requestMatchers("/error").permitAll()
                        // Liveness and database connection check. Details are
                        // shown only where management.endpoint.health.show-details allows.
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
                // Runs once the token is verified, so the clinic is known
                // before any controller or transaction starts.
                .addFilterAfter(new TenantContextFilter(membership), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    private static JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            String role = jwt.getClaimAsString(JwtService.CLAIM_ROLE);
            Collection<GrantedAuthority> authorities =
                    role == null ? List.of() : List.of(new SimpleGrantedAuthority("ROLE_" + role));
            return authorities;
        });
        return converter;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    JwtEncoder jwtEncoder(ClinicPilotProperties properties) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(signingKey(properties)));
    }

    @Bean
    JwtDecoder jwtDecoder(ClinicPilotProperties properties) {
        return NimbusJwtDecoder.withSecretKey(signingKey(properties))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
    }

    private static SecretKey signingKey(ClinicPilotProperties properties) {
        String secret = properties.jwt() == null ? null : properties.jwt().secret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "clinicpilot.jwt.secret must be set and at least " + MIN_SECRET_BYTES + " bytes long");
        }
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }
}
