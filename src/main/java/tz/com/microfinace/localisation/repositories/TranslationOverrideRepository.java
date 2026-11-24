package tz.com.microfinace.localisation.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.localisation.entities.TranslationOverride;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TranslationOverrideRepository extends JpaRepository<TranslationOverride, UUID> {
    List<TranslationOverride> findByTenantIdAndLocale(UUID tenantId, String locale);

    Optional<TranslationOverride> findByTenantIdAndLocaleAndKey(UUID tenantId, String locale, String key);
}
