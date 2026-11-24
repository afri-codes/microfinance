package tz.com.microfinace.ecl.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.ecl.entities.EclOverlay;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EclOverlayRepository extends JpaRepository<EclOverlay, UUID> {
    List<EclOverlay> findByRunIdOrderByCreatedAt(UUID runId);

    Optional<EclOverlay> findByIdAndRunId(UUID id, UUID runId);
}
