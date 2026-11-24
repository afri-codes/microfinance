package tz.com.microfinace.integration.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.integration.entities.ProviderRoute;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProviderRouteRepository extends JpaRepository<ProviderRoute, UUID> {
    Optional<ProviderRoute> findByServiceAndTenantScope(String service, String tenantScope);

    List<ProviderRoute> findAllByOrderByServiceAscTenantScopeAsc();

    List<ProviderRoute> findByPrimarySupplierIdOrSecondarySupplierId(UUID primary, UUID secondary);
}
