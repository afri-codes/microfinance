package tz.com.microfinace.bnpl.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.bnpl.entities.BnplMerchant;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BnplMerchantRepository extends JpaRepository<BnplMerchant, UUID> {
    Optional<BnplMerchant> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<BnplMerchant> findFirstByTenantIdAndClientIdAndStatus(UUID tenantId, String clientId, BnplMerchant.Status status);

    boolean existsByTenantIdAndMerchantNo(UUID tenantId, String merchantNo);

    List<BnplMerchant> findByTenantIdOrderByName(UUID tenantId);
}
