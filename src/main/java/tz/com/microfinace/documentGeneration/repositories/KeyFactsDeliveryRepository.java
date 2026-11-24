package tz.com.microfinace.documentGeneration.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.documentGeneration.entities.KeyFactsDelivery;

import java.util.List;
import java.util.UUID;

public interface KeyFactsDeliveryRepository extends JpaRepository<KeyFactsDelivery, UUID> {
    List<KeyFactsDelivery> findByOfferIdOrderByCreatedAt(UUID offerId);

    boolean existsByOfferId(UUID offerId);
}
