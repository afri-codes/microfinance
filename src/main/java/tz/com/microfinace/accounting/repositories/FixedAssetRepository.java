package tz.com.microfinace.accounting.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.accounting.entities.FixedAsset;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FixedAssetRepository extends JpaRepository<FixedAsset, UUID> {
    List<FixedAsset> findByTenantIdAndStatusOrderByAssetNo(UUID tenantId, FixedAsset.Status status);

    List<FixedAsset> findByTenantIdOrderByAssetNo(UUID tenantId);

    Optional<FixedAsset> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndAssetNo(UUID tenantId, String assetNo);
}
