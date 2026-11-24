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
public interface VaultRepository extends JpaRepository<Vault, UUID> {
    Optional<Vault> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Vault> findByTenantIdAndBranchIdAndCurrency(UUID tenantId, UUID branchId, String currency);

    boolean existsByTenantIdAndCodeIgnoreCase(UUID tenantId, String code);

    List<Vault> findByTenantIdOrderByCode(UUID tenantId);

    List<Vault> findByTenantIdAndBranchId(UUID tenantId, UUID branchId);
}
