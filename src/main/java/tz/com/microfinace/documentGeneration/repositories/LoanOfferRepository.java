package tz.com.microfinace.documentGeneration.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.documentGeneration.entities.LoanOffer;
import tz.com.microfinace.documentGeneration.entities.OfferStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoanOfferRepository extends JpaRepository<LoanOffer, UUID> {
    Optional<LoanOffer> findByIdAndTenantId(UUID id, UUID tenantId);

    List<LoanOffer> findByTenantIdAndApplicationIdOrderByCreatedAtDesc(UUID tenantId, UUID applicationId);

    boolean existsByTenantIdAndApplicationIdAndStatus(UUID tenantId, UUID applicationId, OfferStatus status);

    boolean existsByTenantIdAndOfferNo(UUID tenantId, String offerNo);
}
