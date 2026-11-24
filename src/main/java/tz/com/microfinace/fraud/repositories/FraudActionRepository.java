package tz.com.microfinace.fraud.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fraud.entities.FraudAction;

import java.util.List;
import java.util.UUID;

public interface FraudActionRepository extends JpaRepository<FraudAction, UUID> {
    List<FraudAction> findByCaseIdOrderByCreatedAt(UUID caseId);
}
