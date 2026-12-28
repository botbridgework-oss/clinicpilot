package com.clinicpilot.notification.provider;

/** The default: WhatsApp is not configured, so nothing is queued or sent. */
public class DisabledWhatsAppProvider implements WhatsAppProvider {

    @Override
    public String name() {
        return "DISABLED";
    }

    @Override
    public boolean isEnabled() {
        return false;
    }

    @Override
    public SendResult send(OutboundMessage message) {
        return new Rejected("DISABLED", "WhatsApp is not configured", false);
    }
}
