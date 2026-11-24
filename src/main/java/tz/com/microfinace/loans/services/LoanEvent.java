package tz.com.microfinace.loans.services;

import java.math.BigDecimal;
import java.util.UUID;

/** Lending events (BP section 15.4) for notifications, collections and reporting; reference = application or loan number. */
public record LoanEvent(Type type, UUID tenantId, UUID id, String reference, UUID customerId, BigDecimal amount, UUID actorId) {
    public enum Type { LOAN_APPROVED, LOAN_REJECTED, LOAN_DISBURSED, REPAYMENT_POSTED, REPAYMENT_REVERSED, LOAN_FULLY_PAID, LOAN_CLOSED, LOAN_WRITTEN_OFF, LOAN_RESTRUCTURED, LOAN_RESTRUCTURE_CURED, LOAN_CANCELLED_COOLING_OFF }
}
