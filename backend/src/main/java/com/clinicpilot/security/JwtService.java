package com.clinicpilot.security;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import com.clinicpilot.config.ClinicPilotProperties;

/** Issues the signed access token that carries the user's clinic and role. */
@Service
public class JwtService {

    public static final String CLAIM_CLINIC_ID = "clinic_id";
    public static final String CLAIM_ROLE = "role";
    public static final String CLAIM_NAME = "name";
    public static final String CLAIM_OWNER = "owner";

    private final JwtEncoder encoder;
    private final Duration accessTokenTtl;

    public JwtService(JwtEncoder encoder, ClinicPilotProperties properties) {
        this.encoder = encoder;
        this.accessTokenTtl = properties.jwt().accessTokenTtl();
    }

    public IssuedToken issue(UUID userId, UUID clinicId, String role, String fullName, boolean owner) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("clinicpilot")
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plus(accessTokenTtl))
                .claim(CLAIM_CLINIC_ID, clinicId.toString())
                .claim(CLAIM_ROLE, role)
                .claim(CLAIM_NAME, fullName)
                .claim(CLAIM_OWNER, owner)
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(token, accessTokenTtl.toSeconds());
    }

    public record IssuedToken(String value, long expiresInSeconds) {
    }
}
