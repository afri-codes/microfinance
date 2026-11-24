package tz.com.microfinace.collateral.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.collateral.entities.CollateralAsset;
import tz.com.microfinace.loans.entities.CollateralType;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CollateralAssetRepository extends JpaRepository<CollateralAsset, UUID> {
    Optional<CollateralAsset> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndAssetNo(UUID tenantId, String assetNo);

    Optional<CollateralAsset> findFirstByTenantIdAndTypeAndReferenceIgnoreCaseAndStatusNot(UUID tenantId, CollateralType type, String reference, CollateralAsset.Status status);

    List<CollateralAsset> findByTenantIdAndOwnerCustomerIdOrderByCreatedAt(UUID tenantId, UUID ownerCustomerId);

    List<CollateralAsset> findTop500ByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    List<CollateralAsset> findByTenantIdAndStatusIn(UUID tenantId, Collection<CollateralAsset.Status> statuses);

    long countByTenantIdAndOwnerCustomerIdAndStatus(UUID tenantId, UUID ownerCustomerId, CollateralAsset.Status status);
}
