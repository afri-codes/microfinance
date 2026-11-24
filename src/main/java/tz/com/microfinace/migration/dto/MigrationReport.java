package tz.com.microfinace.migration.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Balance reconciliation of a load (FR-TEN-14, BP-01): what was loaded, the legacy trial balance, and each account the
 * subledgers own (savings control, interest payable, loan portfolio, interest receivable) compared with the trial
 * balance per branch. The rest of the trial balance is posted as it is against the migration clearing account, which
 * is left at zero only when everything agrees. {@code clean} is the condition for sign-off and cut-over.
 */
public record MigrationReport(boolean committed, LocalDateTime ranAt, Map<String, Count> counts, TrialBalance trialBalance, List<Control> controls,
                              List<Clearing> clearing, int screeningHits, List<String> problems, String journalEntryNo, boolean clean) {

    public record Count(int rows, int valid, int invalid) {
    }

    public record TrialBalance(BigDecimal debit, BigDecimal credit, boolean balanced, int lines) {
    }

    /** Net = debit minus credit; difference = migrated minus legacy. */
    public record Control(String accountCode, String branchCode, BigDecimal legacyNet, BigDecimal migratedNet, BigDecimal difference) {
    }

    public record Clearing(String branchCode, BigDecimal residual) {
    }
}
