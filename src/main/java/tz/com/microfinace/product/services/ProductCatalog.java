package tz.com.microfinace.product.services;

import tz.com.microfinace.product.dto.VersionResponse;

import java.time.LocalDate;
import java.util.UUID;

/** For the savings and loans packages: the version of a product that can be sold at a branch on a date. */
public interface ProductCatalog {

    /** Refuses when the product is retired, has no version effective on that date, or is not sold at that branch. */
    VersionResponse requireSellable(UUID tenantId, UUID productId, UUID orgUnitId, LocalDate on);

    /** A specific version (e.g. the one an account was opened on), whatever its status. */
    VersionResponse getVersion(UUID tenantId, UUID productVersionId);
}
