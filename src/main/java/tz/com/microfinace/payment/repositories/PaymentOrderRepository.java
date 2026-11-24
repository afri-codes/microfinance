package tz.com.microfinace.payment.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.payment.entities.PaymentOrder;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentOrderRepository extends JpaRepository<PaymentOrder, UUID> {
    Optional<PaymentOrder> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<PaymentOrder> findByTenantIdAndOrderNo(UUID tenantId, String orderNo);

    Optional<PaymentOrder> findByTenantIdAndEndToEndId(UUID tenantId, String endToEndId);

    boolean existsByTenantIdAndOrderNo(UUID tenantId, String orderNo);

    List<PaymentOrder> findByTenantIdAndStatusInOrderByCreatedAt(UUID tenantId, Collection<PaymentOrder.Status> statuses);
}
