package tz.com.microfinace.billing.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.billing.entities.TenantBilling;

import java.util.Optional;
import java.util.UUID;

public interface TenantBillingRepository extends JpaRepository<TenantBilling, UUID> {
    Optional<TenantBilling> findByTenantId(UUID tenantId);
}
