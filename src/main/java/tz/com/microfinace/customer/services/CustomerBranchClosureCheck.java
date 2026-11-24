package tz.com.microfinace.customer.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.customer.repositories.CustomerRepository;
import tz.com.microfinace.fieldOps.services.OrgUnitClosureCheck;

import java.util.Optional;
import java.util.UUID;

/** A branch is not closed while open customers are still served there (BP-03: migrate customers first). */
@Component
@RequiredArgsConstructor
public class CustomerBranchClosureCheck implements OrgUnitClosureCheck {
    private final CustomerRepository customerRepository;

    @Override
    public Optional<String> blockingReason(UUID tenantId, UUID orgUnitId) {
        long open = customerRepository.countOpenInBranch(tenantId, orgUnitId);
        return open == 0 ? Optional.empty() : Optional.of(open + " open customer(s) are still served there");
    }
}
