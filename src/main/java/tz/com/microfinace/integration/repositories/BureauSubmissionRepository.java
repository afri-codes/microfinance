package tz.com.microfinace.integration.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.integration.entities.BureauSubmission;

import java.util.List;
import java.util.UUID;

public interface BureauSubmissionRepository extends JpaRepository<BureauSubmission, UUID> {
    List<BureauSubmission> findTop60ByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    boolean existsByTenantIdAndPeriodAndStatus(UUID tenantId, String period, BureauSubmission.Status status);
}
