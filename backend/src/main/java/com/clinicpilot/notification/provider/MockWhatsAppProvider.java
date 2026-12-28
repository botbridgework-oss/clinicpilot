package com.clinicpilot.notification.provider;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A stand-in for WhatsApp for local demos and tests. Nothing leaves the
 * machine. Every accepted message is later reported as delivered, the way the
 * real webhook would.
 *
 * <p>To demonstrate failures, the last three digits of the phone number
 * choose the outcome:
 * <ul>
 *   <li>{@code ...999} is rejected for good (as an undeliverable number);</li>
 *   <li>{@code ...998} is rejected as temporarily unavailable, every time, so
 *       it is retried until the attempts run out;</li>
 *   <li>anything else is accepted.</li>
 * </ul>
 */
public class MockWhatsAppProvider implements WhatsAppProvider {

    public static final String ID_PREFIX = "mock-";

    private static final Logger log = LoggerFactory.getLogger(MockWhatsAppProvider.class);

    private final ConcurrentLinkedQueue<AcceptedMessage> awaitingDelivery = new ConcurrentLinkedQueue<>();

    @Override
    public String name() {
        return "MOCK";
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public SendResult send(OutboundMessage message) {
        String phone = message.toE164();
        if (phone.endsWith("999")) {
            log.info("MOCK WhatsApp: rejected {} to {} (undeliverable)", message.templateName(), Phones.mask(phone));
            return new Rejected("131026", "Message undeliverable (simulated)", false);
        }
        if (phone.endsWith("998")) {
            log.info("MOCK WhatsApp: {} to {} temporarily unavailable", message.templateName(), Phones.mask(phone));
            return new Rejected("131016", "Service temporarily unavailable (simulated)", true);
        }
        String id = ID_PREFIX + UUID.randomUUID();
        awaitingDelivery.add(new AcceptedMessage(id, Instant.now()));
        // Parameter values are not logged: they contain the patient's name.
        log.info("MOCK WhatsApp: accepted {} to {} with {} parameters as {}. Nothing was sent.",
                message.templateName(), Phones.mask(phone), message.bodyParams().size(), id);
        return new Accepted(id, "Simulated: accepted by the mock provider; nothing was sent");
    }

    /** Ids of messages accepted at least {@code delay} ago; each is returned once. */
    public List<String> takeDelivered(Instant now, Duration delay) {
        List<String> delivered = new ArrayList<>();
        AcceptedMessage head;
        while ((head = awaitingDelivery.peek()) != null && !head.acceptedAt().plus(delay).isAfter(now)) {
            awaitingDelivery.poll();
            delivered.add(head.id());
        }
        return delivered;
    }

    private record AcceptedMessage(String id, Instant acceptedAt) {
    }
}
