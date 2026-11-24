package tz.com.microfinace.loans.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.loans.entities.DebtCheck;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface DebtCheckRepository extends JpaRepository<DebtCheck, UUID> {
    List<DebtCheck> findByTenantIdAndCreatedAtBetween(UUID tenantId, LocalDateTime from, LocalDateTime to);

    List<DebtCheck> findByApplicationIdOrderByCreatedAt(UUID applicationId);
}
