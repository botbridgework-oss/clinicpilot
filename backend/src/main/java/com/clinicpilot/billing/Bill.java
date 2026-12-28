package com.clinicpilot.billing;

import java.math.BigDecimal;
import java.util.Collection;

/**
 * The money arithmetic of one visit, kept in one place and free of the
 * database so it can be tested directly.
 *
 * <ul>
 *   <li><b>billed</b> is what was charged; null means not billed yet;</li>
 *   <li><b>paid</b> is the sum of payments that have not been voided;</li>
 *   <li><b>pending</b> is billed minus paid, never below zero.</li>
 * </ul>
 */
public record Bill(BigDecimal billed, BigDecimal paid) {

    public static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999.99");

    public static Bill of(BigDecimal billed, Collection<Payment> payments) {
        BigDecimal paid = payments.stream()
                .filter(payment -> !payment.isVoided())
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Bill(billed, paid);
    }

    public BigDecimal pending() {
        if (billed == null) {
            return BigDecimal.ZERO;
        }
        return billed.subtract(paid).max(BigDecimal.ZERO);
    }

    /** A bill cannot be set below what has already been received. */
    public boolean canBeBilledAt(BigDecimal newBilled) {
        return newBilled.compareTo(paid) >= 0;
    }

    /** A payment is accepted only against a bill, and only up to what is still owed. */
    public boolean canAccept(BigDecimal payment) {
        return billed != null && paid.add(payment).compareTo(billed) <= 0;
    }

    /** True for a positive amount of rupees and whole paise within the column's range. */
    public static boolean isValidAmount(BigDecimal amount, boolean zeroAllowed) {
        if (amount == null || amount.scale() > 2 || amount.compareTo(MAX_AMOUNT) > 0) {
            return false;
        }
        return zeroAllowed ? amount.signum() >= 0 : amount.signum() > 0;
    }
}
