package tz.com.microfinace.bnpl.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.bnpl.entities.BnplSettlement;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BnplSettlementRepository extends JpaRepository<BnplSettlement, UUID> {
    Optional<BnplSettlement> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndSettlementNo(UUID tenantId, String settlementNo);

    boolean existsByMerchantIdAndStatus(UUID merchantId, BnplSettlement.Status status);

    List<BnplSettlement> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId);
}
