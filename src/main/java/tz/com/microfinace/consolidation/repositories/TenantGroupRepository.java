package tz.com.microfinace.consolidation.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.consolidation.entities.TenantGroup;

import java.util.List;
import java.util.UUID;

public interface TenantGroupRepository extends JpaRepository<TenantGroup, UUID> {
    List<TenantGroup> findByParentTenantIdOrderByCode(UUID parentTenantId);

    boolean existsByCode(String code);
}
