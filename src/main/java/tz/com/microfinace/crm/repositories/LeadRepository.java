package tz.com.microfinace.crm.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.crm.entities.Lead;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LeadRepository extends JpaRepository<Lead, UUID> {
    Optional<Lead> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndLeadNo(UUID tenantId, String leadNo);

    List<Lead> findByTenantIdAndPhoneIndexAndStatusIn(UUID tenantId, String phoneIndex, Collection<Lead.Status> statuses);

    List<Lead> findByTenantIdAndIdNumberIndexAndStatusIn(UUID tenantId, String idNumberIndex, Collection<Lead.Status> statuses);

    long countByTenantIdAndAssignedToAndStatusIn(UUID tenantId, UUID assignedTo, Collection<Lead.Status> statuses);

    List<Lead> findTop200ByTenantIdAndStatusInOrderByCreatedAtDesc(UUID tenantId, Collection<Lead.Status> statuses);

    List<Lead> findByTenantIdAndCreatedAtBetween(UUID tenantId, LocalDateTime from, LocalDateTime to);
}
