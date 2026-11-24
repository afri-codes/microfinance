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
public interface CashMovementRepository extends JpaRepository<CashMovement, UUID> {
    Optional<CashMovement> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndMovementNo(UUID tenantId, String movementNo);

    List<CashMovement> findByTillSessionIdOrderByCreatedAt(UUID tillSessionId);

    List<CashMovement> findByTenantIdAndStatusInOrderByCreatedAt(UUID tenantId, Collection<MovementStatus> statuses);

    List<CashMovement> findByVaultIdAndStatusIn(UUID vaultId, Collection<MovementStatus> statuses);

    Optional<CashMovement> findByTenantIdAndReferenceAndType(UUID tenantId, String reference, MovementType type);

    List<CashMovement> findByTenantIdAndReference(UUID tenantId, String reference);
}
