package tz.com.microfinace.fieldApp.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fieldApp.entities.FieldDevice;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FieldDeviceRepository extends JpaRepository<FieldDevice, UUID> {
    Optional<FieldDevice> findByTenantIdAndDeviceId(UUID tenantId, String deviceId);

    Optional<FieldDevice> findByIdAndTenantId(UUID id, UUID tenantId);

    List<FieldDevice> findByTenantIdAndStatusOrderByCreatedAt(UUID tenantId, FieldDevice.Status status);

    List<FieldDevice> findByTenantIdAndUserId(UUID tenantId, UUID userId);

    boolean existsByTenantIdAndReceiptPrefix(UUID tenantId, String receiptPrefix);
}
