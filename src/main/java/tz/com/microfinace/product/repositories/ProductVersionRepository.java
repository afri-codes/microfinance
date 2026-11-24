package tz.com.microfinace.product.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.product.entities.ProductVersion;
import tz.com.microfinace.product.entities.VersionStatus;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ProductVersionRepository extends JpaRepository<ProductVersion, UUID> {
    List<ProductVersion> findByProductIdOrderByVersionNoDesc(UUID productId);

    Optional<ProductVersion> findByProductIdAndVersionNo(UUID productId, int versionNo);

    Optional<ProductVersion> findByIdAndTenantId(UUID id, UUID tenantId);

    List<ProductVersion> findByProductIdAndStatusIn(UUID productId, Collection<VersionStatus> statuses);
}
