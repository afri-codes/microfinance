package tz.com.microfinace.cards.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.cards.entities.CardDispute;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CardDisputeRepository extends JpaRepository<CardDispute, UUID> {
    Optional<CardDispute> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndDisputeNo(UUID tenantId, String disputeNo);

    boolean existsByAuthorisationIdAndStatus(UUID authorisationId, CardDispute.Status status);

    Optional<CardDispute> findByTenantIdAndDisputeNo(UUID tenantId, String disputeNo);

    List<CardDispute> findTop200ByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    List<CardDispute> findByTenantIdAndStatusAndSettlementIdIsNull(UUID tenantId, CardDispute.Status status);

    List<CardDispute> findByTenantIdAndStatusIn(UUID tenantId, Collection<CardDispute.Status> statuses);

    List<CardDispute> findBySettlementId(UUID settlementId);
}
