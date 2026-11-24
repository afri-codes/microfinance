package tz.com.microfinace.privacy.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.privacy.entities.ConsentPurpose;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConsentPurposeRepository extends JpaRepository<ConsentPurpose, UUID> {
    List<ConsentPurpose> findByTenantIdOrderByCode(UUID tenantId);

    Optional<ConsentPurpose> findByTenantIdAndCode(UUID tenantId, String code);

    boolean existsByTenantId(UUID tenantId);
}
