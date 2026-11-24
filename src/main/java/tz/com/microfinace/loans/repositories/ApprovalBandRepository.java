package tz.com.microfinace.loans.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.loans.entities.ApprovalBand;

import java.util.List;
import java.util.UUID;

public interface ApprovalBandRepository extends JpaRepository<ApprovalBand, UUID> {
    List<ApprovalBand> findByTenantIdOrderByFromAmount(UUID tenantId);

    void deleteByTenantId(UUID tenantId);
}
