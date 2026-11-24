package tz.com.microfinace.reporting.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.reporting.entities.RegulatoryFile;

import java.util.Optional;
import java.util.UUID;

public interface RegulatoryFileRepository extends JpaRepository<RegulatoryFile, UUID> {
    Optional<RegulatoryFile> findByIdAndTenantId(UUID id, UUID tenantId);
}
