package tz.com.microfinace.accounting.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.accounting.entities.BookSettings;

import java.util.Optional;
import java.util.UUID;

public interface BookSettingsRepository extends JpaRepository<BookSettings, UUID> {
    Optional<BookSettings> findByTenantId(UUID tenantId);
}
