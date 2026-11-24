package tz.com.microfinace.billing.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.billing.entities.SubscriptionInvoice;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionInvoiceRepository extends JpaRepository<SubscriptionInvoice, UUID> {
    boolean existsByInvoiceNo(String invoiceNo);

    Optional<SubscriptionInvoice> findByTenantIdAndPeriod(UUID tenantId, String period);

    List<SubscriptionInvoice> findByTenantIdOrderByPeriodDesc(UUID tenantId);

    List<SubscriptionInvoice> findByTenantIdAndStatusIn(UUID tenantId, Collection<SubscriptionInvoice.Status> statuses);

    List<SubscriptionInvoice> findTop500ByStatusInOrderByDueOn(Collection<SubscriptionInvoice.Status> statuses);
}
