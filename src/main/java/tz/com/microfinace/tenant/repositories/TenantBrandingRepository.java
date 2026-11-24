package tz.com.microfinace.tenant.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.tenant.entities.TenantBranding;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface TenantBrandingRepository extends JpaRepository<TenantBranding, UUID> {
    Optional<TenantBranding> findByTenantId(UUID tenantId);

    boolean existsByCustomDomainIgnoreCaseAndTenantIdNot(String customDomain, UUID tenantId);
}
