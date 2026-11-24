package tz.com.microfinace.opsGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.opsGovernance.entities.Evidence;

import java.util.UUID;

public interface EvidenceRepository extends JpaRepository<Evidence, UUID> {
    java.util.List<Evidence> findTop50ByControlIdOrderByCollectedAtDesc(UUID controlId);
}
