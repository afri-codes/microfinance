package tz.com.microfinace.compliance.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.compliance.entities.AlertStatus;
import tz.com.microfinace.compliance.entities.AmlAlert;
import tz.com.microfinace.compliance.entities.HoldState;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AmlAlertRepository extends JpaRepository<AmlAlert, UUID> {
    Optional<AmlAlert> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<AmlAlert> findFirstByTenantIdAndTransactionRefOrderByCreatedAtDesc(UUID tenantId, String transactionRef);

    boolean existsByTenantIdAndAlertNo(UUID tenantId, String alertNo);

    List<AmlAlert> findByCaseIdOrderByCreatedAt(UUID caseId);

    /** The queue: held payments first, then by score. */
    @Query("select a from AmlAlert a where a.tenantId = :t and (:status is null or a.status = :status) and (:hold is null or a.holdState = :hold)"
            + " order by case when a.holdState = tz.com.microfinace.compliance.entities.HoldState.HELD then 0 else 1 end, a.score desc, a.createdAt")
    Page<AmlAlert> queue(@Param("t") UUID tenantId, @Param("status") AlertStatus status, @Param("hold") HoldState hold, Pageable pageable);

    List<AmlAlert> findByTenantIdAndCreatedAtAfter(UUID tenantId, java.time.LocalDateTime since);
}
