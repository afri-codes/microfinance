package tz.com.microfinace.product.services;

import java.time.LocalDate;
import java.util.UUID;

/** Published after a product version goes live or a product is retired (product.product.lifecycle.v1). */
public record ProductLifecycleEvent(Type type, UUID tenantId, UUID productId, String productCode, Integer versionNo,
                                    LocalDate effectiveFrom, UUID actorId) {
    public enum Type { PRODUCT_PUBLISHED, PRODUCT_RETIRED }
}
