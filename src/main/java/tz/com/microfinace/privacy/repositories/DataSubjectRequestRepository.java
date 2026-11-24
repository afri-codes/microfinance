package tz.com.microfinace.privacy.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.privacy.entities.DataSubjectRequest;
import tz.com.microfinace.privacy.entities.DsrStatus;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DataSubjectRequestRepository extends JpaRepository<DataSubjectRequest, UUID> {
    Optional<DataSubjectRequest> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndRequestNo(UUID tenantId, String requestNo);

    @Query("select r from DataSubjectRequest r where r.tenantId = :t and (:status is null or r.status = :status)"
            + " and (:customerId is null or r.customerId = :customerId) order by r.dueDate, r.createdAt")
    Page<DataSubjectRequest> search(@Param("t") UUID tenantId, @Param("status") DsrStatus status, @Param("customerId") UUID customerId, Pageable pageable);

    @Query("select r from DataSubjectRequest r where r.tenantId = :t and r.status in (tz.com.microfinace.privacy.entities.DsrStatus.RECEIVED,"
            + " tz.com.microfinace.privacy.entities.DsrStatus.VERIFIED) and r.dueDate < :today order by r.dueDate")
    List<DataSubjectRequest> overdue(@Param("t") UUID tenantId, @Param("today") LocalDate today);
}
