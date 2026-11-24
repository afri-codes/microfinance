package tz.com.microfinace.loans.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.fieldOps.services.OrgUnitClosureCheck;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.loans.repositories.LoanRepository;

import java.util.Optional;
import java.util.UUID;

/** A branch is not closed while it has active loans (BP-03: migrate the portfolio first). */
@Component
@RequiredArgsConstructor
public class LoanBranchClosureCheck implements OrgUnitClosureCheck {
    private final LoanRepository loanRepository;

    @Override
    public Optional<String> blockingReason(UUID tenantId, UUID orgUnitId) {
        long active = loanRepository.countByTenantIdAndBranchIdAndStatus(tenantId, orgUnitId, LoanStatus.ACTIVE);
        return active == 0 ? Optional.empty() : Optional.of(active + " active loan(s) are booked there");
    }
}
