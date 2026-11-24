package tz.com.microfinace.insurance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.insurance.entities.PremiumRemittance;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PremiumRemittanceRepository extends JpaRepository<PremiumRemittance, UUID> {
    Optional<PremiumRemittance> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndRemittanceNo(UUID tenantId, String remittanceNo);

    boolean existsByInsurerIdAndStatus(UUID insurerId, PremiumRemittance.Status status);

    List<PremiumRemittance> findByTenantIdAndStatus(UUID tenantId, PremiumRemittance.Status status);
}
