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
public interface TillRepository extends JpaRepository<Till, UUID> {
    Optional<Till> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndCodeIgnoreCase(UUID tenantId, String code);

    List<Till> findByTenantIdOrderByCode(UUID tenantId);

    List<Till> findByTenantIdAndTellerUserIdAndStatus(UUID tenantId, UUID tellerUserId, TillStatus status);

    boolean existsByTenantIdAndBranchIdAndStatus(UUID tenantId, UUID branchId, TillStatus status);

    boolean existsByTenantIdAndStatus(UUID tenantId, TillStatus status);
}
