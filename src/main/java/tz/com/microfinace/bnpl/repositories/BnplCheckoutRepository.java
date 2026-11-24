package tz.com.microfinace.bnpl.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.bnpl.entities.BnplCheckout;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BnplCheckoutRepository extends JpaRepository<BnplCheckout, UUID> {
    Optional<BnplCheckout> findByTenantIdAndCode(UUID tenantId, String code);

    Optional<BnplCheckout> findByIdAndMerchantId(UUID id, UUID merchantId);

    Optional<BnplCheckout> findByMerchantIdAndOrderRef(UUID merchantId, String orderRef);

    boolean existsByTenantIdAndCode(UUID tenantId, String code);

    List<BnplCheckout> findByTenantIdAndCustomerIdAndStatus(UUID tenantId, UUID customerId, BnplCheckout.Status status);

    List<BnplCheckout> findByMerchantIdAndStatusAndSettlementIdIsNull(UUID merchantId, BnplCheckout.Status status);

    List<BnplCheckout> findBySettlementId(UUID settlementId);

    List<BnplCheckout> findTop200ByTenantIdAndStatusInOrderByCreatedAtDesc(UUID tenantId, Collection<BnplCheckout.Status> statuses);
}
