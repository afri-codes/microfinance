package tz.com.microfinace.kyc.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.kyc.entities.KycTierLimit;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface KycTierLimitRepository extends JpaRepository<KycTierLimit, UUID> {
    Optional<KycTierLimit> findByTenantIdAndTierAndCurrency(UUID tenantId, KycTier tier, String currency);

    List<KycTierLimit> findByTenantIdOrderByCurrencyAscTierAsc(UUID tenantId);
}
