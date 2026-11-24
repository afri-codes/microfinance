package tz.com.microfinace.loans.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.customer.services.CustomerClosureCheck;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.loans.repositories.LoanRepository;

import java.util.Optional;
import java.util.UUID;

/** A customer is not closed while a loan is active (BP-11: no active loans). */
@Component
@RequiredArgsConstructor
public class LoanCustomerClosureCheck implements CustomerClosureCheck {
    private final LoanRepository loanRepository;

    @Override
    public Optional<String> blockingReason(UUID tenantId, UUID customerId) {
        int active = loanRepository.findByTenantIdAndCustomerIdAndStatus(tenantId, customerId, LoanStatus.ACTIVE).size();
        return active == 0 ? Optional.empty() : Optional.of(active + " loan(s) are still active");
    }
}
