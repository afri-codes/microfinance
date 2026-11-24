package tz.com.microfinace.groups.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.groups.entities.GroupSettings;

import java.util.Optional;
import java.util.UUID;

public interface GroupSettingsRepository extends JpaRepository<GroupSettings, UUID> {
    Optional<GroupSettings> findByTenantId(UUID tenantId);
}
