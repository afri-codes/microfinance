package tz.com.microfinace.cards.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.cards.entities.CardSettlement;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CardSettlementRepository extends JpaRepository<CardSettlement, UUID> {
    Optional<CardSettlement> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndSettlementNo(UUID tenantId, String settlementNo);

    List<CardSettlement> findByTenantIdAndStatus(UUID tenantId, CardSettlement.Status status);

    List<CardSettlement> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
