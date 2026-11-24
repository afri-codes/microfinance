package tz.com.microfinace.cards.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.cards.entities.Card;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CardRepository extends JpaRepository<Card, UUID> {
    Optional<Card> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Card> findByTenantIdAndProcessorToken(UUID tenantId, String processorToken);

    boolean existsByTenantIdAndCardNo(UUID tenantId, String cardNo);

    List<Card> findByTenantIdAndCustomerIdOrderByCreatedAtDesc(UUID tenantId, UUID customerId);

    List<Card> findTop200ByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    List<Card> findByTenantIdAndStatusIn(UUID tenantId, java.util.Collection<Card.Status> statuses);
}
