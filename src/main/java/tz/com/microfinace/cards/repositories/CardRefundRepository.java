package tz.com.microfinace.cards.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.cards.entities.CardRefund;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CardRefundRepository extends JpaRepository<CardRefund, UUID> {
    Optional<CardRefund> findByCardIdAndRefundId(UUID cardId, String refundId);

    List<CardRefund> findByTenantIdAndSettlementIdIsNull(UUID tenantId);

    List<CardRefund> findBySettlementId(UUID settlementId);
}
