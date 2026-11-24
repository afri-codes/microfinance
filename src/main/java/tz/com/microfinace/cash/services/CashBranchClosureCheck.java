package tz.com.microfinace.cash.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.cash.entities.TillStatus;
import tz.com.microfinace.cash.entities.Vault;
import tz.com.microfinace.cash.repositories.TillRepository;
import tz.com.microfinace.cash.repositories.VaultRepository;
import tz.com.microfinace.fieldOps.services.OrgUnitClosureCheck;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/** A branch is not closed while its vault holds cash or it has active tills (BP-03). */
@Component
@RequiredArgsConstructor
public class CashBranchClosureCheck implements OrgUnitClosureCheck {
    private final VaultRepository vaultRepository;
    private final TillRepository tillRepository;

    @Override
    public Optional<String> blockingReason(UUID tenantId, UUID orgUnitId) {
        BigDecimal cash = vaultRepository.findByTenantIdAndBranchId(tenantId, orgUnitId).stream().map(Vault::getBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean tills = tillRepository.existsByTenantIdAndBranchIdAndStatus(tenantId, orgUnitId, TillStatus.ACTIVE);
        if (cash.signum() == 0 && !tills) return Optional.empty();
        return Optional.of(cash.signum() != 0 ? "its vault holds " + cash.toPlainString() + "; bank or transfer it" : "deactivate its tills");
    }
}
