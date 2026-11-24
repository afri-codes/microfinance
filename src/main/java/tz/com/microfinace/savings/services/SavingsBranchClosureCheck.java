package tz.com.microfinace.savings.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.fieldOps.services.OrgUnitClosureCheck;
import tz.com.microfinace.savings.repositories.SavingsAccountRepository;

import java.util.Optional;
import java.util.UUID;

/** A branch is not closed while savings accounts are kept there (BP-03: migrate accounts first). */
@Component
@RequiredArgsConstructor
public class SavingsBranchClosureCheck implements OrgUnitClosureCheck {
    private final SavingsAccountRepository accountRepository;

    @Override
    public Optional<String> blockingReason(UUID tenantId, UUID orgUnitId) {
        long open = accountRepository.countOpenInBranch(tenantId, orgUnitId);
        return open == 0 ? Optional.empty() : Optional.of(open + " open savings account(s) are kept there");
    }
}
