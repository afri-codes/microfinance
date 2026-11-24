package tz.com.microfinace.selfService.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.selfService.entities.Complaint;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ComplaintRepository extends JpaRepository<Complaint, UUID> {
    Optional<Complaint> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndComplaintNo(UUID tenantId, String complaintNo);

    List<Complaint> findByTenantIdAndCustomerIdOrderByCreatedAtDesc(UUID tenantId, UUID customerId);

    List<Complaint> findByTenantIdAndStatusOrderByDueAt(UUID tenantId, Complaint.Status status);

    List<Complaint> findByTenantIdAndStatusInOrderByDueAt(UUID tenantId, java.util.Collection<Complaint.Status> statuses);

    List<Complaint> findByTenantIdAndCreatedAtBetween(UUID tenantId, java.time.LocalDateTime from, java.time.LocalDateTime to);
}
