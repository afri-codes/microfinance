package tz.com.microfinace.groups.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.groups.entities.GroupMember;

import java.util.List;
import java.util.UUID;

public interface GroupMemberRepository extends JpaRepository<GroupMember, UUID> {
    List<GroupMember> findByGroupIdAndLeftOnIsNullOrderByJoinedOn(UUID groupId);

    List<GroupMember> findByTenantIdAndCustomerIdAndLeftOnIsNull(UUID tenantId, UUID customerId);
}
