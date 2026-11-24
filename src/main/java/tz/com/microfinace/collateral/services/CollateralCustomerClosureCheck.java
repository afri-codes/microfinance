package tz.com.microfinace.collateral.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.collateral.entities.CollateralAsset;
import tz.com.microfinace.collateral.repositories.CollateralAssetRepository;
import tz.com.microfinace.customer.services.CustomerClosureCheck;

import java.util.Optional;
import java.util.UUID;

/** A customer is not closed while an asset of theirs is pledged (BP-11, BP-19). */
@Component
@RequiredArgsConstructor
public class CollateralCustomerClosureCheck implements CustomerClosureCheck {
    private final CollateralAssetRepository assetRepository;

    @Override
    public Optional<String> blockingReason(UUID tenantId, UUID customerId) {
        long n = assetRepository.countByTenantIdAndOwnerCustomerIdAndStatus(tenantId, customerId, CollateralAsset.Status.PLEDGED);
        return n == 0 ? Optional.empty() : Optional.of(n + " asset(s) are still pledged as collateral");
    }
}
