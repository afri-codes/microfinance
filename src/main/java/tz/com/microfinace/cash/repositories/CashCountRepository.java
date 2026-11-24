package tz.com.microfinace.cash.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.cash.entities.*;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CashCountRepository extends JpaRepository<CashCount, UUID> {
    List<CashCount> findByTillSessionIdOrderByCreatedAtDesc(UUID tillSessionId);

    List<CashCount> findByVaultIdOrderByCreatedAtDesc(UUID vaultId);

    List<CashCount> findByTenantIdAndInvestigationOrderByCreatedAt(UUID tenantId, String investigation);

    java.util.Optional<CashCount> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTillSessionIdAndInvestigation(UUID tillSessionId, String investigation);
}
