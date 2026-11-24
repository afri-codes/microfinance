package tz.com.microfinace.eod.services;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** A module's balances to reconcile against the ledger at end of day (BP-34 step 10), keyed "account|CCY". */
public interface SubledgerSource {
    String name();

    Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId);

    /** True for asset-like accounts (debit balances), false for liabilities. */
    boolean debitNormal();
}
