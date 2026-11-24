package tz.com.microfinace.ecl.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.ecl.entities.EclParameter;

import java.util.List;
import java.util.UUID;

public interface EclParameterRepository extends JpaRepository<EclParameter, UUID> {
    List<EclParameter> findByTenantIdOrderByStage(UUID tenantId);

    void deleteByTenantId(UUID tenantId);
}
