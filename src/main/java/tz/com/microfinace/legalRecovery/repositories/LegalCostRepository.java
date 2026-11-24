package tz.com.microfinace.legalRecovery.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.legalRecovery.entities.LegalCost;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LegalCostRepository extends JpaRepository<LegalCost, UUID> {
    Optional<LegalCost> findById(UUID id);

    List<LegalCost> findByCaseIdOrderByCreatedAt(UUID caseId);
}
