package tz.com.microfinace.groups.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.groups.entities.VslaCycle;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VslaCycleRepository extends JpaRepository<VslaCycle, UUID> {
    Optional<VslaCycle> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<VslaCycle> findFirstByGroupIdAndStatus(UUID groupId, VslaCycle.Status status);

    List<VslaCycle> findByGroupIdOrderByCycleNoDesc(UUID groupId);
}
