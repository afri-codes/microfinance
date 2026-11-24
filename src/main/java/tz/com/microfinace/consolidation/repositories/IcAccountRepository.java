package tz.com.microfinace.consolidation.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.consolidation.entities.IcAccount;

import java.util.List;
import java.util.UUID;

public interface IcAccountRepository extends JpaRepository<IcAccount, UUID> {
    List<IcAccount> findByGroupId(UUID groupId);

    boolean existsByGroupIdAndTenantIdAndAccountCode(UUID groupId, UUID tenantId, String accountCode);
}
