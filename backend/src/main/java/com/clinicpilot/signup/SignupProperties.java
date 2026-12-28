package com.clinicpilot.signup;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param emailProvider {@code disabled} (default), {@code log} (demo only: the code is
 *                      written to the server log) or {@code brevo}
 */
@ConfigurationProperties(prefix = "clinicpilot.signup")
public record SignupProperties(String emailProvider, String brevoApiKey, String senderEmail, String senderName) {
}
