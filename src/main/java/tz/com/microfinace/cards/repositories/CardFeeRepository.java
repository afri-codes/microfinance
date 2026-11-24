package tz.com.microfinace.cards.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.cards.entities.CardFee;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CardFeeRepository extends JpaRepository<CardFee, UUID> {
    Optional<CardFee> findByTenantIdAndReference(UUID tenantId, String reference);

    Optional<CardFee> findByIdAndTenantId(UUID id, UUID tenantId);

    List<CardFee> findByTenantIdAndStatus(UUID tenantId, CardFee.Status status);

    List<CardFee> findByStatus(CardFee.Status status);

    List<CardFee> findByCardIdOrderByCreatedAtDesc(UUID cardId);
}
