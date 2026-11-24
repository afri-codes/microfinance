package tz.com.microfinace.cards.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.cards.entities.CardAuthorisation;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CardAuthorisationRepository extends JpaRepository<CardAuthorisation, UUID> {
    Optional<CardAuthorisation> findByCardIdAndAuthId(UUID cardId, String authId);

    List<CardAuthorisation> findByCardIdAndStatusInAndCreatedAtAfter(UUID cardId, Collection<CardAuthorisation.Status> statuses, LocalDateTime after);

    List<CardAuthorisation> findByTenantIdAndStatusAndSettlementIdIsNull(UUID tenantId, CardAuthorisation.Status status);

    List<CardAuthorisation> findBySettlementId(UUID settlementId);

    List<CardAuthorisation> findTop50ByCardIdOrderByCreatedAtDesc(UUID cardId);
}
