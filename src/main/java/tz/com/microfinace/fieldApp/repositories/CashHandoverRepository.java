package tz.com.microfinace.fieldApp.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fieldApp.entities.CashHandover;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CashHandoverRepository extends JpaRepository<CashHandover, UUID> {
    Optional<CashHandover> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndHandoverNo(UUID tenantId, String handoverNo);

    List<CashHandover> findByTenantIdAndStatusInOrderByCreatedAt(UUID tenantId, java.util.Collection<CashHandover.Status> statuses);

    boolean existsByTenantIdAndOfficerIdAndStatus(UUID tenantId, UUID officerId, CashHandover.Status status);
}
