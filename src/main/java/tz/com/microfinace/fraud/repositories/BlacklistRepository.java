package tz.com.microfinace.fraud.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fraud.entities.BlacklistEntry;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BlacklistRepository extends JpaRepository<BlacklistEntry, UUID> {
    Optional<BlacklistEntry> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<BlacklistEntry> findFirstByTenantIdAndKindAndValueIndexAndStatus(UUID tenantId, BlacklistEntry.Kind kind, String valueIndex, BlacklistEntry.Status status);

    List<BlacklistEntry> findByTenantIdAndStatusOrderByCreatedAtDesc(UUID tenantId, BlacklistEntry.Status status);
}
