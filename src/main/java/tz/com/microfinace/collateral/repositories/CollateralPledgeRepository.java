package tz.com.microfinace.collateral.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.collateral.entities.CollateralPledge;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CollateralPledgeRepository extends JpaRepository<CollateralPledge, UUID> {
    Optional<CollateralPledge> findByIdAndTenantId(UUID id, UUID tenantId);

    List<CollateralPledge> findByTenantIdAndApplicationId(UUID tenantId, UUID applicationId);

    List<CollateralPledge> findByLoanId(UUID loanId);

    List<CollateralPledge> findByAssetIdOrderByCreatedAt(UUID assetId);

    List<CollateralPledge> findByAssetIdAndStatusIn(UUID assetId, Collection<CollateralPledge.Status> statuses);

    List<CollateralPledge> findTop500ByTenantIdAndStatusInOrderByCreatedAt(UUID tenantId, Collection<CollateralPledge.Status> statuses);
}
