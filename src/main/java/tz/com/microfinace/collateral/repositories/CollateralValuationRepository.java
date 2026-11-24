package tz.com.microfinace.collateral.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.collateral.entities.CollateralValuation;

import java.util.List;
import java.util.UUID;

public interface CollateralValuationRepository extends JpaRepository<CollateralValuation, UUID> {
    List<CollateralValuation> findByAssetIdOrderByValuedOnDescCreatedAtDesc(UUID assetId);

    boolean existsByAssetIdAndStatus(UUID assetId, CollateralValuation.Status status);
}
