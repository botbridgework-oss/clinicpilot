package com.clinicpilot.notification.webhook;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.config.ClinicPilotProperties;
import com.clinicpilot.notification.DeliveryReportService;
import com.clinicpilot.notification.provider.WhatsAppProvider;
import com.clinicpilot.notification.webhook.MetaWebhookPayload.DeliveryReport;
import com.clinicpilot.notification.webhook.MetaWebhookPayload.InboundText;
import com.clinicpilot.notification.webhook.MetaWebhookPayload.Parsed;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The endpoint Meta calls. It is open to the internet, so every POST must
 * carry a valid signature made with the app secret; anything else is refused
 * before the body is read as JSON. It only exists when the Meta provider is
 * active.
 */
@RestController
@RequestMapping("/api/v1/webhooks/whatsapp")
public class MetaWebhookController {

    private static final Logger log = LoggerFactory.getLogger(MetaWebhookController.class);

    private final DeliveryReportService deliveryReports;
    private final ObjectMapper objectMapper;
    private final boolean active;
    private final String appSecret;
    private final String verifyToken;
    private final String businessAccountId;

    public MetaWebhookController(DeliveryReportService deliveryReports, ObjectMapper objectMapper,
                                 WhatsAppProvider provider, ClinicPilotProperties properties) {
        this.deliveryReports = deliveryReports;
        this.objectMapper = objectMapper;
        this.active = "META".equals(provider.name());
        ClinicPilotProperties.Meta meta = properties.whatsapp().meta();
        this.appSecret = meta == null ? null : meta.appSecret();
        this.verifyToken = meta == null ? null : meta.webhookVerifyToken();
        this.businessAccountId = meta == null ? null : meta.businessAccountId();
    }

    /**
     * Meta's one-time check when the webhook is registered: echo the challenge
     * if the verify token matches the one configured here.
     */
    @GetMapping(produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> verify(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge) {
        if (!active) {
            return ResponseEntity.notFound().build();
        }
        if ("subscribe".equals(mode) && challenge != null && MetaSignature.sameText(token, verifyToken)) {
            return ResponseEntity.ok(challenge);
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }

    @PostMapping
    public ResponseEntity<Void> receive(
            @RequestBody(required = false) byte[] body,
            @RequestHeader(name = MetaSignature.HEADER, required = false) String signature) {
        if (!active) {
            return ResponseEntity.notFound().build();
        }
        byte[] payload = body == null ? new byte[0] : body;
        if (!MetaSignature.isValid(payload, signature, appSecret)) {
            log.warn("WhatsApp webhook call with a missing or wrong signature was refused");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        Parsed parsed;
        try {
            parsed = MetaWebhookPayload.parse(objectMapper.readTree(payload), businessAccountId);
        } catch (IOException e) {
            return ResponseEntity.badRequest().build();
        }

        // Each item is handled on its own: one bad item must not make Meta
        // resend the whole batch, which would repeat the good ones.
        for (DeliveryReport report : parsed.reports()) {
            try {
                deliveryReports.deliveryReport(report.messageId(), report.status(), report.at(),
                        report.errorCode(), report.errorMessage());
            } catch (RuntimeException e) {
                log.error("Could not record a WhatsApp delivery report", e);
            }
        }
        for (InboundText reply : parsed.replies()) {
            try {
                if (DeliveryReportService.isOptOut(reply.text())) {
                    deliveryReports.optOut(reply.from());
                }
            } catch (RuntimeException e) {
                log.error("Could not record a WhatsApp opt-out", e);
            }
        }
        return ResponseEntity.ok().build();
    }
}
