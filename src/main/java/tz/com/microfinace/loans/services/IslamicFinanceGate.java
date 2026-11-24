package tz.com.microfinace.loans.services;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A Murabaha sale (BP-67), answered by the islamicFinance package: the asset is owned, then sold on at the contract's fixed price. */
public interface IslamicFinanceGate {
    /** The institution owns the asset and the application sells it at the contract's cost and profit; throws otherwise. */
    void requireSaleReady(UUID tenantId, UUID applicationId, String contractNo, BigDecimal cost, BigDecimal profit);

    /** The sale is booked: ownership passes to the customer and the receivable is the sale price. */
    void sold(UUID tenantId, UUID applicationId, UUID loanId, String loanNo, LocalDate on, UUID actorId);
}
