package com.clinicpilot.security.tenant;

import java.io.IOException;
import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.security.JwtService;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Sets the clinic for the request from the verified access token, and clears
 * it when the request ends. The clinic is never read from the request itself,
 * and a token whose user no longer belongs to that clinic is refused.
 */
public class TenantContextFilter extends OncePerRequestFilter {

    private final MembershipCheck membership;

    public TenantContextFilter(MembershipCheck membership) {
        this.membership = membership;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        UUID clinicId = clinicOf(SecurityContextHolder.getContext().getAuthentication());
        if (clinicId == null) {
            filterChain.doFilter(request, response);
            return;
        }
        TenantContext.set(clinicId);
        try {
            if (!membership.isMember(CurrentUser.from(
                    ((JwtAuthenticationToken) SecurityContextHolder.getContext().getAuthentication()).getToken()))) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                return;
            }
            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }

    private static UUID clinicOf(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken token) {
            String claim = token.getToken().getClaimAsString(JwtService.CLAIM_CLINIC_ID);
            if (claim != null) {
                try {
                    return UUID.fromString(claim);
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }
        }
        return null;
    }
}
