package tz.com.microfinace.modelGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.modelGovernance.entities.ModelVersion;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ModelVersionRepository extends JpaRepository<ModelVersion, UUID> {
    Optional<ModelVersion> findByModelIdAndVersion(UUID modelId, int version);

    List<ModelVersion> findByModelIdOrderByVersionDesc(UUID modelId);

    Optional<ModelVersion> findFirstByModelIdOrderByVersionDesc(UUID modelId);

    Optional<ModelVersion> findFirstByModelIdAndStatus(UUID modelId, ModelVersion.Status status);

    List<ModelVersion> findByModelIdAndStatusIn(UUID modelId, Collection<ModelVersion.Status> statuses);

    /** The last approved version a rollback returns to. */
    Optional<ModelVersion> findFirstByModelIdAndStatusOrderByDeployedAtDesc(UUID modelId, ModelVersion.Status status);
}
