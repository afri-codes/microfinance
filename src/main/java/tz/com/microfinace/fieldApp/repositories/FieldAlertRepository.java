package tz.com.microfinace.fieldApp.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fieldApp.entities.FieldAlert;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FieldAlertRepository extends JpaRepository<FieldAlert, UUID> {
    boolean existsByTenantIdAndDedupeKey(UUID tenantId, String dedupeKey);

    Optional<FieldAlert> findByIdAndTenantId(UUID id, UUID tenantId);

    List<FieldAlert> findByTenantIdAndStatusOrderByCreatedAt(UUID tenantId, FieldAlert.Status status);
}
