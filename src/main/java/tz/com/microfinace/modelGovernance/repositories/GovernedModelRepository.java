package tz.com.microfinace.modelGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.modelGovernance.entities.GovernedModel;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GovernedModelRepository extends JpaRepository<GovernedModel, UUID> {
    Optional<GovernedModel> findByIdAndTenantId(UUID id, UUID tenantId);

    List<GovernedModel> findByTenantIdOrderByCode(UUID tenantId);

    boolean existsByTenantIdAndCode(UUID tenantId, String code);

    Optional<GovernedModel> findFirstByTenantIdAndTypeAndStatus(UUID tenantId, GovernedModel.Type type, GovernedModel.Status status);

    Optional<GovernedModel> findFirstByTenantIdAndTypeOrderByCreatedAtDesc(UUID tenantId, GovernedModel.Type type);

    List<GovernedModel> findByStatus(GovernedModel.Status status);
}
