package tz.com.microfinace.reporting.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.reporting.entities.Insider;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InsiderRepository extends JpaRepository<Insider, UUID> {
    List<Insider> findByTenantIdOrderByCreatedAt(UUID tenantId);

    Optional<Insider> findByIdAndTenantId(UUID id, UUID tenantId);
}
