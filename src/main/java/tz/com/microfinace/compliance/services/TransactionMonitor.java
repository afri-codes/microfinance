package tz.com.microfinace.compliance.services;

import tz.com.microfinace.compliance.entities.AmlOutcome;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Real-time AML monitoring (BP-61, FR-CMP-01) for savings and loans: called before money moves. A held outbound payment
 * waits for compliance (an {@link AmlHoldDecided} event follows); a blocked one is refused. The decision is remembered
 * per reference, so a retry gets the same answer.
 */
public interface TransactionMonitor {

    /**
     * @param reference        unique per transaction, e.g. "SAVINGS_WITHDRAWAL:&lt;idempotency key&gt;"
     * @param type             SAVINGS_DEPOSIT, SAVINGS_WITHDRAWAL, LOAN_DISBURSEMENT, LOAN_REPAYMENT
     * @param counterpartyName payee or sender, when known: screened against the lists
     * @param lastActivity     the account's last customer activity before this one (dormancy)
     * @param hints            facts only the caller knows, e.g. EARLY_REPAYMENT
     */
    record Check(UUID tenantId, UUID customerId, String reference, String type, boolean outbound, String channel, BigDecimal amount, String currency,
                 String accountRef, String counterpartyName, LocalDate lastActivity, Set<String> hints, UUID actorId) {
    }

    record Decision(AmlOutcome outcome, UUID alertId, int score, List<String> scenarios) {
        public boolean held() {
            return outcome == AmlOutcome.HOLD;
        }

        public boolean blocked() {
            return outcome == AmlOutcome.BLOCK;
        }
    }

    Decision check(Check check);
}
