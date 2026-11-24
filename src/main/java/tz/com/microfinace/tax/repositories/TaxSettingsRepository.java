package tz.com.microfinace.tax.repositories;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import tz.com.microfinace.tax.entities.TaxSettings;

import java.util.Optional;
import java.util.UUID;

public interface TaxSettingsRepository extends JpaRepository<TaxSettings, UUID> {
    Optional<TaxSettings> findByTenantId(UUID tenantId);

    /** For the receipt number sequence. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TaxSettings> findForUpdateByTenantId(UUID tenantId);
}
