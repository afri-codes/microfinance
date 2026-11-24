package tz.com.microfinace.savings.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.savings.entities.HoldStatus;
import tz.com.microfinace.savings.entities.SavingsHold;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SavingsHoldRepository extends JpaRepository<SavingsHold, UUID> {
    List<SavingsHold> findByAccountIdAndStatus(UUID accountId, HoldStatus status);

    List<SavingsHold> findByAccountIdOrderByCreatedAtDesc(UUID accountId);

    Optional<SavingsHold> findByIdAndAccountId(UUID id, UUID accountId);

    List<SavingsHold> findByTenantIdAndStatusAndExpiresOnBefore(UUID tenantId, HoldStatus status, LocalDate date);
}
