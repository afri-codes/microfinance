package tz.com.microfinace.loans.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.loans.entities.SettlementOffer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SettlementOfferRepository extends JpaRepository<SettlementOffer, UUID> {
    Optional<SettlementOffer> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<SettlementOffer> findFirstByTenantIdAndLoanIdAndStatusOrderByCreatedAtDesc(UUID tenantId, UUID loanId, SettlementOffer.Status status);

    List<SettlementOffer> findByTenantIdAndStatusOrderByCreatedAt(UUID tenantId, SettlementOffer.Status status);
}
