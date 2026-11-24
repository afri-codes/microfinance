package tz.com.microfinace.consolidation.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.consolidation.entities.GroupEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GroupEntityRepository extends JpaRepository<GroupEntity, UUID> {
    List<GroupEntity> findByGroupIdOrderByCreatedAt(UUID groupId);

    Optional<GroupEntity> findByGroupIdAndTenantId(UUID groupId, UUID tenantId);

    List<GroupEntity> findByTenantIdAndStatus(UUID tenantId, GroupEntity.Status status);
}
