package tz.com.microfinace.loans.services;

import java.math.BigDecimal;
import java.util.UUID;

/** Before a value-chain loan is paid to the supplier (BP-70), answered by the valueChain package: a confirmed delivery note covers it. */
public interface ValueChainGate {
    void requireDelivery(UUID tenantId, UUID applicationId, String deliveryNoteNo, BigDecimal amount);
}
