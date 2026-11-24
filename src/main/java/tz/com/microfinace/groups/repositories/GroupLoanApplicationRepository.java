package tz.com.microfinace.groups.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.groups.entities.GroupLoanApplication;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GroupLoanApplicationRepository extends JpaRepository<GroupLoanApplication, UUID> {
    Optional<GroupLoanApplication> findByIdAndTenantId(UUID id, UUID tenantId);

    List<GroupLoanApplication> findByGroupIdOrderByCreatedAtDesc(UUID groupId);
}
