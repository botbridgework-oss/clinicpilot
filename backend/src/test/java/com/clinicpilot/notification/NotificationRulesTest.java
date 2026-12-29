package com.clinicpilot.notification;

import static com.clinicpilot.notification.NotificationStatus.CANCELLED;
import static com.clinicpilot.notification.NotificationStatus.DELIVERED;
import static com.clinicpilot.notification.NotificationStatus.FAILED;
import static com.clinicpilot.notification.NotificationStatus.PENDING;
import static com.clinicpilot.notification.NotificationStatus.READ;
import static com.clinicpilot.notification.NotificationStatus.SENDING;
import static com.clinicpilot.notification.NotificationStatus.SENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.clinicpilot.config.ClinicPilotProperties;
import com.clinicpilot.notification.MessageTemplates.Message;
import com.clinicpilot.notification.provider.Phones;

/** Pure rules of the notification module. No database, no network. */
class NotificationRulesTest {

    @Nested
    class Templates {

        private final MessageTemplates templates = new MessageTemplates(new ClinicPilotProperties.Templates(
                "appointment_confirmation", "appointment_reminder", "follow_up_reminder", "treatment_check",
                "en"));

        @Test
        void confirmationAndReminderCarryNameClinicDateAndTime() {
            Message confirmation = templates.appointmentConfirmation(
                    "Asha Synthetic", "Synthetic Clinic A", LocalDate.of(2027, 3, 16), LocalTime.of(9, 15));
            Message reminder = templates.appointmentReminder(
                    "Asha Synthetic", "Synthetic Clinic A", LocalDate.of(2027, 3, 16), LocalTime.of(17, 0));

            assertThat(confirmation.templateName()).isEqualTo("appointment_confirmation");
            assertThat(confirmation.languageCode()).isEqualTo("en");
            assertThat(confirmation.params())
                    .containsExactly("Asha Synthetic", "Synthetic Clinic A", "Tue, 16 Mar 2027", "9:15 AM");
            assertThat(reminder.templateName()).isEqualTo("appointment_reminder");
            assertThat(reminder.params())
                    .containsExactly("Asha Synthetic", "Synthetic Clinic A", "Tue, 16 Mar 2027", "5:00 PM");
        }

        @Test
        void followUpCarriesNameClinicDateAndClinicPhone() {
            Message followUp = templates.followUp(
                    "Asha Synthetic", "Synthetic Clinic A", LocalDate.of(2027, 3, 22), "+910000000100");

            assertThat(followUp.templateName()).isEqualTo("follow_up_reminder");
            assertThat(followUp.params())
                    .containsExactly("Asha Synthetic", "Synthetic Clinic A", "Mon, 22 Mar 2027", "+910000000100");
        }

        @Test
        void thereIsNoWayToPassMedicalDetailsIntoAMessage() {
            // The builders take only a name, a clinic, a date, a time, a phone and
            // (treatment check) the random token of a private link.
            // If someone adds a parameter for anything else, this fails and makes
            // them think about whether it belongs in a WhatsApp message.
            for (var method : MessageTemplates.class.getDeclaredMethods()) {
                if (!method.getReturnType().equals(Message.class)) {
                    continue;
                }
                assertThat(java.util.List.of(method.getParameterTypes()))
                        .as("parameters of %s", method.getName())
                        .isSubsetOf(String.class, LocalDate.class, LocalTime.class);
                assertThat(method.getParameterCount()).as("parameter count of %s", method.getName()).isLessThanOrEqualTo(4);
            }
        }

        @Test
        void parametersAreSingleLineAndBounded() {
            Message message = templates.appointmentConfirmation(
                    "  Asha\n\tSynthetic   Kulkarni  ", "A".repeat(200), LocalDate.of(2027, 3, 16), LocalTime.NOON);

            assertThat(message.params().get(0)).isEqualTo("Asha Synthetic Kulkarni");
            assertThat(message.params().get(1)).hasSize(60);
        }
    }

    @Nested
    class Retries {

        private final Instant now = Instant.parse("2027-03-14T04:30:00Z");

        @Test
        void delaysGrowWithEachAttemptUntilTheAttemptsRunOut() {
            RetryPolicy policy = new RetryPolicy(5);

            assertThat(policy.nextAttempt(1, now)).contains(now.plus(Duration.ofMinutes(1)));
            assertThat(policy.nextAttempt(2, now)).contains(now.plus(Duration.ofMinutes(5)));
            assertThat(policy.nextAttempt(3, now)).contains(now.plus(Duration.ofMinutes(15)));
            assertThat(policy.nextAttempt(4, now)).contains(now.plus(Duration.ofMinutes(30)));
            assertThat(policy.nextAttempt(5, now)).isEmpty();
            assertThat(policy.nextAttempt(9, now)).isEmpty();
        }

        @Test
        void aSingleAttemptPolicyNeverRetries() {
            assertThat(new RetryPolicy(1).nextAttempt(1, now)).isEmpty();
            assertThatThrownBy(() -> new RetryPolicy(0)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    class DeliveryReports {

        @Test
        void aMessageMovesForwardThroughSentDeliveredRead() {
            assertThat(SENDING.afterDeliveryReport(SENT)).contains(SENT);
            assertThat(SENT.afterDeliveryReport(DELIVERED)).contains(DELIVERED);
            assertThat(DELIVERED.afterDeliveryReport(READ)).contains(READ);
            // Reports can skip a step.
            assertThat(SENT.afterDeliveryReport(READ)).contains(READ);
            assertThat(SENDING.afterDeliveryReport(DELIVERED)).contains(DELIVERED);
        }

        @Test
        void lateOrRepeatedReportsNeverMoveAMessageBackwards() {
            assertThat(DELIVERED.afterDeliveryReport(SENT)).isEmpty();
            assertThat(READ.afterDeliveryReport(DELIVERED)).isEmpty();
            assertThat(READ.afterDeliveryReport(SENT)).isEmpty();
            assertThat(DELIVERED.afterDeliveryReport(DELIVERED)).isEmpty();
            assertThat(SENT.afterDeliveryReport(SENT)).isEmpty();
        }

        @Test
        void aFailureReportAppliesOnlyBeforeDelivery() {
            assertThat(SENT.afterDeliveryReport(FAILED)).contains(FAILED);
            assertThat(SENDING.afterDeliveryReport(FAILED)).contains(FAILED);
            assertThat(DELIVERED.afterDeliveryReport(FAILED)).isEmpty();
            assertThat(READ.afterDeliveryReport(FAILED)).isEmpty();
        }

        @Test
        void reportsDoNotReviveFinishedOrUnsentMessages() {
            for (NotificationStatus settled : new NotificationStatus[] {PENDING, FAILED, CANCELLED}) {
                for (NotificationStatus reported : new NotificationStatus[] {SENT, DELIVERED, READ, FAILED}) {
                    assertThat(settled.afterDeliveryReport(reported)).as("%s + %s", settled, reported).isEmpty();
                }
            }
            assertThat(SENT.afterDeliveryReport(PENDING)).isEmpty();
            assertThat(SENT.afterDeliveryReport(CANCELLED)).isEmpty();
        }
    }

    @Nested
    class PhoneHelpers {

        @Test
        void masksAllButTheCountryCodeAndLastFourDigits() {
            assertThat(Phones.mask("+919812345678")).isEqualTo("+91******5678");
            assertThat(Phones.mask("12345")).isEqualTo("****");
            assertThat(Phones.mask(null)).isEqualTo("****");
        }

        @Test
        void convertsBetweenE164AndTheDigitsWhatsAppUses() {
            assertThat(Phones.digitsOnly("+919812345678")).isEqualTo("919812345678");
            assertThat(Phones.toE164("919812345678")).isEqualTo("+919812345678");
        }
    }
}
