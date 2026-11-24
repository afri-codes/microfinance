package tz.com.microfinace.savings.services;

import java.math.BigDecimal;
import java.util.UUID;

/** Savings events (BP section 15.4) for notifications, AML monitoring and reporting. */
public record SavingsEvent(Type type, UUID tenantId, UUID accountId, String accountNo, UUID customerId, BigDecimal amount, UUID actorId) {
    public enum Type { SAVINGS_ACCOUNT_OPENED, SAVINGS_DEPOSITED, SAVINGS_WITHDRAWN, SAVINGS_INTEREST_POSTED, ACCOUNT_DORMANT, SAVINGS_ACCOUNT_CLOSED }
}
