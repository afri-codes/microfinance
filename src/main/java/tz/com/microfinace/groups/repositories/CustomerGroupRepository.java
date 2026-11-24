package tz.com.microfinace.groups.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.groups.entities.CustomerGroup;
import tz.com.microfinace.groups.entities.GroupStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerGroupRepository extends JpaRepository<CustomerGroup, UUID> {
    Optional<CustomerGroup> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndGroupNo(UUID tenantId, String groupNo);

    List<CustomerGroup> findByTenantIdOrderByName(UUID tenantId);

    List<CustomerGroup> findByTenantIdAndStatusOrderByName(UUID tenantId, GroupStatus status);

    List<CustomerGroup> findByTenantIdAndOfficerIdAndStatus(UUID tenantId, UUID officerId, GroupStatus status);
}
