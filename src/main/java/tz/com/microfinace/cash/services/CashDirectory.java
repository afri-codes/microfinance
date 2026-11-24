package tz.com.microfinace.cash.services;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** For end-of-day: cash held in vaults and open tills, and what holds back the day's close. */
public interface CashDirectory {

    boolean tillsInUse(UUID tenantId);

    BigDecimal vaultCash(UUID tenantId);

    /** Cash that open (and counted, not yet closed) till sessions should hold. */
    BigDecimal tillCash(UUID tenantId);

    /** Ledger accounts of vault and till cash. */
    String vaultAccount(UUID tenantId);

    String tillAccount(UUID tenantId);

    /** Tills of that day or earlier still open, and vault movements waiting for confirmation or receipt (BP-34 step 1). */
    List<String> openItems(UUID tenantId, LocalDate upTo);

    /** Vault cash keyed "account|CCY", so each currency is reconciled against its own ledger amounts (E-30). */
    java.util.Map<String, BigDecimal> vaultCashByAccount(UUID tenantId);

    /** Cash in open and counted till sessions keyed "account|CCY". */
    java.util.Map<String, BigDecimal> tillCashByAccount(UUID tenantId);

    /** For data migration: why the branch cannot take a vault opening balance in this currency (no vault), or empty. */
    java.util.Optional<String> vaultOpeningProblem(UUID tenantId, UUID branchId, String currency);

    /**
     * For data migration: the vault cash counted at cut-over joins the branch vault, so the vault and the ledger
     * account the migration journal debits agree (BP-34 reconciliation).
     */
    void recordVaultOpening(UUID tenantId, UUID branchId, String currency, BigDecimal amount, String reference, UUID actorId);
}
