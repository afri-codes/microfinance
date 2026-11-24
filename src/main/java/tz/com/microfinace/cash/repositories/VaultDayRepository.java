package tz.com.microfinace.cash.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.cash.entities.VaultDay;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VaultDayRepository extends JpaRepository<VaultDay, UUID> {
    Optional<VaultDay> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<VaultDay> findFirstByVaultIdAndStatusInOrderByBusinessDateDesc(UUID vaultId, Collection<VaultDay.Status> statuses);

    boolean existsByVaultIdAndBusinessDate(UUID vaultId, LocalDate businessDate);

    List<VaultDay> findByTenantIdAndStatusIn(UUID tenantId, Collection<VaultDay.Status> statuses);

    List<VaultDay> findByVaultIdOrderByBusinessDateDesc(UUID vaultId);
}
