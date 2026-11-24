package tz.com.microfinace.insurance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.insurance.entities.InsuranceCover;

import java.util.List;
import java.util.UUID;

public interface InsuranceCoverRepository extends JpaRepository<InsuranceCover, UUID> {
    List<InsuranceCover> findByTenantIdAndProductIdAndActiveTrue(UUID tenantId, UUID productId);

    List<InsuranceCover> findByTenantId(UUID tenantId);

    java.util.Optional<InsuranceCover> findByTenantIdAndProductIdAndCoverType(UUID tenantId, UUID productId, InsuranceCover.CoverType coverType);
}
