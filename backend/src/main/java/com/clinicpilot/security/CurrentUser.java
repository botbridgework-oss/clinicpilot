package com.clinicpilot.security;

import java.util.UUID;

import org.springframework.security.oauth2.jwt.Jwt;

/** The signed-in user, read from the verified access token. */
public record CurrentUser(UUID userId, UUID clinicId, String role, String fullName, boolean owner) {

    public boolean isDoctor() {
        return "DOCTOR".equals(role);
    }

    public static CurrentUser from(Jwt jwt) {
        return new CurrentUser(
                UUID.fromString(jwt.getSubject()),
                UUID.fromString(jwt.getClaimAsString(JwtService.CLAIM_CLINIC_ID)),
                jwt.getClaimAsString(JwtService.CLAIM_ROLE),
                jwt.getClaimAsString(JwtService.CLAIM_NAME),
                Boolean.TRUE.equals(jwt.getClaimAsBoolean(JwtService.CLAIM_OWNER)));
    }
}
