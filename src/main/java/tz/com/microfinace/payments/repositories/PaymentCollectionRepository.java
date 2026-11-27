package tz.com.microfinace.payments.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.payments.entities.CollectionStatus;
import tz.com.microfinace.payments.entities.PaymentCollection;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentCollectionRepository extends JpaRepository<PaymentCollection, UUID> {
    Optional<PaymentCollection> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<PaymentCollection> findByReference(String reference);

    java.util.List<PaymentCollection> findTop200ByStatusAndPaidAtBefore(tz.com.microfinace.payments.entities.CollectionStatus status, java.time.LocalDateTime before);

    @Query("select c from PaymentCollection c where c.tenantId = :tenantId and (:status is null or c.status = :status) order by c.createdAt desc")
    Page<PaymentCollection> search(@Param("tenantId") UUID tenantId, @Param("status") CollectionStatus status, Pageable pageable);
}
