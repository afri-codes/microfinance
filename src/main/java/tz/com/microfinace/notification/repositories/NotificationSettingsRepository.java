package tz.com.microfinace.notification.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.notification.entities.NotificationSettings;

import java.util.Optional;
import java.util.UUID;

public interface NotificationSettingsRepository extends JpaRepository<NotificationSettings, UUID> {
    Optional<NotificationSettings> findByTenantId(UUID tenantId);
}
