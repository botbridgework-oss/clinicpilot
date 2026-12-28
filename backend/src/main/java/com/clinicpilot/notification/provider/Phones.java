package com.clinicpilot.notification.provider;

/** Phone number helpers for the messaging code. */
public final class Phones {

    private Phones() {
    }

    /** {@code +919812345678} becomes {@code +91******5678}, for logs. */
    public static String mask(String phone) {
        if (phone == null || phone.length() <= 7) {
            return "****";
        }
        return phone.substring(0, 3) + "*".repeat(phone.length() - 7) + phone.substring(phone.length() - 4);
    }

    /** The form the Cloud API expects: digits only, with country code, no plus sign. */
    public static String digitsOnly(String e164) {
        return e164.replaceAll("[^0-9]", "");
    }

    /** Turns the digits WhatsApp reports ({@code 919812345678}) back into E.164. */
    public static String toE164(String waId) {
        return "+" + digitsOnly(waId);
    }
}
