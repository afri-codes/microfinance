package tz.com.microfinace.common.tenancy;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * The tenant whose rows the current thread may see in the database (row-level security, {@link TenantRowSecurity}).
 * Set per request from the caller's access token; empty for platform staff, schedulers and public callbacks, which
 * are not limited by the database (their services filter by tenant themselves).
 */
public final class TenantScope {
    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private TenantScope() {
    }

    public static UUID current() {
        return CURRENT.get();
    }

    static void set(UUID tenantId) {
        if (tenantId == null) CURRENT.remove();
        else CURRENT.set(tenantId);
    }

    static void clear() {
        CURRENT.remove();
    }

    /**
     * Runs work that legitimately reads several tenants (a group's consolidation reads its member entities) without the
     * database limit. Call it outside the transaction: the limit is applied when a connection is taken.
     */
    public static <T> T acrossTenants(Supplier<T> work) {
        UUID previous = CURRENT.get();
        CURRENT.remove();
        try {
            return work.get();
        } finally {
            set(previous);
        }
    }
}
