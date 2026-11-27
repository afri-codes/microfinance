package tz.com.microfinace.privacy.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.privacy.entities.RegionMove;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface RegionMoveRepository extends JpaRepository<RegionMove, UUID> {
    boolean existsByTenantIdAndStatusIn(UUID tenantId, Collection<RegionMove.Status> statuses);

    List<RegionMove> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
