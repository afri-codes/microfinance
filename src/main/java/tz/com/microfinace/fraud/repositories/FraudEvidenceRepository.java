package tz.com.microfinace.fraud.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fraud.entities.FraudEvidence;

import java.util.List;
import java.util.UUID;

public interface FraudEvidenceRepository extends JpaRepository<FraudEvidence, UUID> {
    List<FraudEvidence> findByCaseIdOrderByCreatedAt(UUID caseId);
}
