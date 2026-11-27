package tz.com.microfinace.tenant.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.tenant.entities.TenantExit;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantExitRepository extends JpaRepository<TenantExit, UUID> {
    Optional<TenantExit> findByTenantId(UUID tenantId);

    List<TenantExit> findByStatusAndPurgeAfterBefore(TenantExit.Status status, LocalDate date);
}
