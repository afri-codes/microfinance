package tz.com.microfinace.legalRecovery.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.legalRecovery.entities.LegalStep;

import java.util.List;
import java.util.UUID;

public interface LegalStepRepository extends JpaRepository<LegalStep, UUID> {
    List<LegalStep> findByCaseIdOrderByStepDateAscCreatedAtAsc(UUID caseId);
}
