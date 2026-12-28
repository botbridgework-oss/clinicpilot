package com.clinicpilot.notification;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.clinicpilot.notification.provider.Phones;
import com.clinicpilot.security.tenant.TenantContext;

/**
 * Handles what comes back from WhatsApp: delivery reports for messages we
 * sent, and replies from patients who want to stop receiving them.
 *
 * <p>Both arrive without a signed-in user, so the clinic is not known up
 * front. A delivery report is matched to its clinic by the message id, and
 * then processed under that clinic's normal isolation.
 */
@Service
public class DeliveryReportService {

    private static final Logger log = LoggerFactory.getLogger(DeliveryReportService.class);

    /** Replies that withdraw consent. Compared after trimming and upper-casing. */
    private static final Set<String> OPT_OUT_WORDS = Set.of("STOP", "UNSUBSCRIBE", "OPT OUT", "OPTOUT", "STOP ALL");

    private final NotificationRepository notifications;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public DeliveryReportService(NotificationRepository notifications, JdbcTemplate jdbc,
                                 PlatformTransactionManager transactionManager) {
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /**
     * @param reported SENT, DELIVERED, READ or FAILED
     * @return true if the message was found and its status changed
     */
    public boolean deliveryReport(String providerMessageId, NotificationStatus reported, Instant at,
                                  String errorCode, String errorMessage) {
        List<UUID> clinicIds = jdbc.queryForList(
                "select notification_find_clinic_by_wa_message_id(?)", UUID.class, providerMessageId);
        UUID clinicId = clinicIds.isEmpty() ? null : clinicIds.get(0);
        if (clinicId == null) {
            // Not one of ours, or the report overtook our own record of the send.
            log.info("Delivery report for an unknown WhatsApp message id; ignored");
            return false;
        }
        Boolean changed = TenantContext.callAs(clinicId, () -> transactions.execute(status ->
                notifications.findByWaMessageIdForUpdate(providerMessageId)
                        .map(row -> {
                            boolean applied = row.applyDeliveryReport(reported, at, errorCode, errorMessage);
                            if (applied) {
                                notifications.saveAndFlush(row);
                                if (reported == NotificationStatus.FAILED) {
                                    log.warn("WhatsApp reported message {} as failed: code={}", row.getId(), errorCode);
                                }
                            }
                            return applied;
                        })
                        .orElse(false)));
        return Boolean.TRUE.equals(changed);
    }

    public static boolean isOptOut(String replyText) {
        return replyText != null && OPT_OUT_WORDS.contains(replyText.trim().toUpperCase(Locale.ROOT));
    }

    /**
     * A patient replied with an opt-out word. Consent is withdrawn for every
     * patient record with that number and their unsent messages are cancelled.
     *
     * @param waId the sender as WhatsApp reports it: digits with country code
     * @return the number of patient records changed
     */
    public int optOut(String waId) {
        String phone = Phones.toE164(waId);
        Integer changed = jdbc.queryForObject("select notification_opt_out_phone(?)", Integer.class, phone);
        log.info("WhatsApp opt-out reply from {}: {} patient record(s) updated", Phones.mask(phone), changed);
        return changed == null ? 0 : changed;
    }
}
