package tz.com.microfinace.payment.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.payment.entities.InboundCredit;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InboundCreditRepository extends JpaRepository<InboundCredit, UUID> {
    Optional<InboundCredit> findByTenantIdAndEndToEndId(UUID tenantId, String endToEndId);

    List<InboundCredit> findByTenantIdAndStatusOrderByCreatedAt(UUID tenantId, InboundCredit.Status status);
}
