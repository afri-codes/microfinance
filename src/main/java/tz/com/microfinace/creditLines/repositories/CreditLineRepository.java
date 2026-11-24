package tz.com.microfinace.creditLines.repositories;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.creditLines.entities.CreditLine;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreditLineRepository extends JpaRepository<CreditLine, UUID> {
    Optional<CreditLine> findByIdAndTenantId(UUID id, UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from CreditLine l where l.id = :id and l.tenantId = :t")
    Optional<CreditLine> lock(@Param("id") UUID id, @Param("t") UUID tenantId);

    List<CreditLine> findByTenantIdAndStatusIn(UUID tenantId, Collection<CreditLine.Status> statuses);

    List<CreditLine> findByTenantIdAndCustomerIdOrderByCreatedAtDesc(UUID tenantId, UUID customerId);

    List<CreditLine> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    boolean existsByTenantIdAndLineNo(UUID tenantId, String lineNo);
}
