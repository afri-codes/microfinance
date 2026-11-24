package tz.com.microfinace.ecl.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.ecl.entities.EclScenario;

import java.util.List;
import java.util.UUID;

public interface EclScenarioRepository extends JpaRepository<EclScenario, UUID> {
    List<EclScenario> findByTenantIdOrderByName(UUID tenantId);

    void deleteByTenantId(UUID tenantId);
}
