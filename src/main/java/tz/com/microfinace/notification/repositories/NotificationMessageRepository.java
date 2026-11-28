package tz.com.microfinace.notification.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.notification.entities.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface NotificationMessageRepository extends JpaRepository<NotificationMessage, UUID> {
    boolean existsByTenantIdAndEventKey(UUID tenantId, String eventKey);

    java.util.List<NotificationMessage> findTop500ByStatusAndSendAfterLessThanEqualOrderBySendAfter(tz.com.microfinace.notification.entities.MessageStatus status, LocalDateTime now);

    @Query("select m from NotificationMessage m where m.tenantId = :tenantId and (:customerId is null or m.customerId = :customerId)"
            + " and (:status is null or m.status = :status) order by m.createdAt desc")
    Page<NotificationMessage> search(@Param("tenantId") UUID tenantId, @Param("customerId") UUID customerId, @Param("status") MessageStatus status, Pageable pageable);

    long countByTenantIdAndStatusAndCreatedAtBetween(UUID tenantId, MessageStatus status, LocalDateTime from, LocalDateTime to);

    java.util.Optional<tz.com.microfinace.notification.entities.NotificationMessage> findFirstByDeliveryRef(String deliveryRef);

    /** Messages handed to notification-service in a period, whatever their delivery outcome since (SMS usage, BP-02). */
    java.util.List<NotificationMessage> findByTenantIdAndQueuedAtIsNotNullAndCreatedAtBetween(UUID tenantId, LocalDateTime from, LocalDateTime to);
}
