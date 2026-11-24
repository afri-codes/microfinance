package tz.com.microfinace.notification.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.notification.entities.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface NotificationTemplateRepository extends JpaRepository<NotificationTemplate, UUID> {
    Optional<NotificationTemplate> findByIdAndTenantId(UUID id, UUID tenantId);

    List<NotificationTemplate> findByTenantIdOrderByEventAscLanguageAsc(UUID tenantId);

    List<NotificationTemplate> findByTenantIdAndEventAndLanguageAndStatus(UUID tenantId, NotificationEvent event, String language, TemplateStatus status);
}
