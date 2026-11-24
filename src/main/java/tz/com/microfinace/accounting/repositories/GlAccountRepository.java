package tz.com.microfinace.accounting.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.accounting.entities.AccountStatus;
import tz.com.microfinace.accounting.entities.GlAccount;
import tz.com.microfinace.accounting.entities.SystemAccount;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface GlAccountRepository extends JpaRepository<GlAccount, UUID> {
    Optional<GlAccount> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<GlAccount> findByTenantIdAndCodeIgnoreCase(UUID tenantId, String code);

    List<GlAccount> findByTenantIdAndCodeIn(UUID tenantId, Collection<String> codes);

    List<GlAccount> findByTenantIdOrderByCode(UUID tenantId);

    boolean existsByTenantId(UUID tenantId);

    boolean existsByTenantIdAndCodeIgnoreCase(UUID tenantId, String code);

    boolean existsByTenantIdAndParentIdAndStatus(UUID tenantId, UUID parentId, AccountStatus status);

    Optional<GlAccount> findByTenantIdAndSystemAccount(UUID tenantId, SystemAccount systemAccount);
}
