package tz.com.microfinace.savings.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.customer.services.CustomerClosureCheck;
import tz.com.microfinace.savings.repositories.SavingsAccountRepository;

import java.util.Optional;
import java.util.UUID;

/** A customer is not closed while savings accounts are open (BP-11: zero balances). */
@Component
@RequiredArgsConstructor
public class SavingsCustomerClosureCheck implements CustomerClosureCheck {
    private final SavingsAccountRepository accountRepository;

    @Override
    public Optional<String> blockingReason(UUID tenantId, UUID customerId) {
        int open = accountRepository.findOpenByCustomer(tenantId, customerId).size();
        return open == 0 ? Optional.empty() : Optional.of(open + " savings account(s) are still open");
    }
}
