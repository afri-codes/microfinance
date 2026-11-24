package tz.com.microfinace.bnpl.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.bnpl.entities.BnplRefund;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BnplRefundRepository extends JpaRepository<BnplRefund, UUID> {
    Optional<BnplRefund> findByCheckoutIdAndMerchantRef(UUID checkoutId, String merchantRef);

    List<BnplRefund> findByMerchantIdAndSettlementIdIsNull(UUID merchantId);

    List<BnplRefund> findByCheckoutIdOrderByCreatedAt(UUID checkoutId);

    List<BnplRefund> findBySettlementId(UUID settlementId);
}
