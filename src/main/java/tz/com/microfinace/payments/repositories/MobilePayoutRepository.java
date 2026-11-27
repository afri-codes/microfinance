package tz.com.microfinace.payments.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.payments.entities.MobilePayout;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MobilePayoutRepository extends JpaRepository<MobilePayout, UUID> {
    Optional<MobilePayout> findByReference(String reference);

    Optional<MobilePayout> findByIdAndTenantId(UUID id, UUID tenantId);

    List<MobilePayout> findTop100ByStatusAndNextAttemptAtBeforeOrderByNextAttemptAt(MobilePayout.Status status, LocalDateTime before);

    List<MobilePayout> findByTenantIdAndStatusInOrderByCreatedAtDesc(UUID tenantId, Collection<MobilePayout.Status> statuses);
}
