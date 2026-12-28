package com.clinicpilot.security.tenant;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Holds the clinic the current thread is acting for.
 *
 * <p>The clinic id always comes from a trusted source: the authenticated
 * user's token, or one of the tenant discovery functions in the database
 * (login, token refresh, WhatsApp webhook, reminder scheduler). It is never
 * taken from a request parameter or body.
 *
 * <p>The tenant must be set before a transaction starts, because the database
 * connection is tagged with it at checkout (see {@link TenantAwareDataSource}).
 */
public final class TenantContext {

    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static Optional<UUID> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** The current clinic, or an exception if the code path has none. */
    public static UUID require() {
        UUID clinicId = CURRENT.get();
        if (clinicId == null) {
            throw new IllegalStateException("No clinic is set for the current thread");
        }
        return clinicId;
    }

    public static void set(UUID clinicId) {
        if (clinicId == null) {
            throw new IllegalArgumentException("clinicId must not be null");
        }
        CURRENT.set(clinicId);
    }

    public static void clear() {
        CURRENT.remove();
    }

    /**
     * Runs {@code work} as the given clinic and restores the previous state
     * afterwards. Use this in schedulers and webhooks, where there is no
     * request filter to set and clear the tenant.
     */
    public static <T> T callAs(UUID clinicId, Supplier<T> work) {
        UUID previous = CURRENT.get();
        set(clinicId);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    public static void runAs(UUID clinicId, Runnable work) {
        callAs(clinicId, () -> {
            work.run();
            return null;
        });
    }
}
