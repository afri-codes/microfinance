package tz.com.microfinace.insurance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.insurance.entities.Insurer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InsurerRepository extends JpaRepository<Insurer, UUID> {
    Optional<Insurer> findByIdAndTenantId(UUID id, UUID tenantId);

    List<Insurer> findByTenantIdOrderByName(UUID tenantId);
}
