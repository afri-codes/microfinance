package tz.com.microfinace.loans.services;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Ghost-loan checks before money leaves (BP-39), answered by the fraud package: an open fraud case freezes the payout,
 * and insider signals strong enough open one.
 */
public interface DisbursementFraudCheck {
    /**
     * @param officerId    the application's loan officer
     * @param decidedBy    who approved the application
     * @param authorisedBy who authorises the payout now
     * @return null when the payout may go; otherwise why it is frozen (with the case number)
     */
    String check(UUID tenantId, UUID applicationId, String applicationNo, UUID customerId, UUID officerId, UUID decidedBy, UUID authorisedBy,
                 BigDecimal amount, String currency);
}
