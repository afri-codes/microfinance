package tz.com.microfinace.delinquency.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.delinquency.entities.Bucket;
import tz.com.microfinace.delinquency.entities.CaseStatus;
import tz.com.microfinace.delinquency.entities.DelinquencyCase;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DelinquencyCaseRepository extends JpaRepository<DelinquencyCase, UUID> {
    Optional<DelinquencyCase> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<DelinquencyCase> findFirstByTenantIdAndLoanIdAndStatus(UUID tenantId, UUID loanId, CaseStatus status);

    List<DelinquencyCase> findByTenantIdAndStatus(UUID tenantId, CaseStatus status);

    long countByTenantIdAndStatusAndAssignedTo(UUID tenantId, CaseStatus status, UUID assignedTo);

    @Query("select c from DelinquencyCase c where c.tenantId = :t and c.status = tz.com.microfinace.delinquency.entities.CaseStatus.OPEN"
            + " and (:bucket is null or c.bucket = :bucket) and (:assignee is null or c.assignedTo = :assignee) and (:branch is null or c.branchId = :branch)"
            + " order by c.priorityScore desc, c.dpd desc")
    List<DelinquencyCase> queue(@Param("t") UUID tenantId, @Param("bucket") Bucket bucket, @Param("assignee") UUID assignee, @Param("branch") UUID branch);

    List<DelinquencyCase> findByTenantIdAndOpenedOnBetween(UUID tenantId, LocalDate from, LocalDate to);
}
