package tz.com.microfinace.ecl.dto;

import tz.com.microfinace.ecl.entities.EclOverlay;
import tz.com.microfinace.ecl.entities.EclRun;
import tz.com.microfinace.ecl.entities.LoanFlag;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Requests and views of IFRS 9 ECL (BP-54, W-63). Amounts are in the base currency. */
public final class EclDtos {
    private EclDtos() {
    }

    /** BR-33: staging rules, PD/LGD per stage (productId empty = the default for every product) and scenarios. */
    public record Settings(boolean enabled, int stage2Dpd, int stage3Dpd, String allowanceAccount, String expenseAccount,
                           List<Parameter> parameters, List<Scenario> scenarios) {
    }

    /** pdPercent: yearly probability of default; lgdPercent: loss given default. */
    public record Parameter(UUID productId, int stage, BigDecimal pdPercent, BigDecimal lgdPercent) {
    }

    public record Scenario(String name, BigDecimal weightPercent, BigDecimal pdMultiplier, BigDecimal lgdMultiplier) {
    }

    /** asOf: default today. */
    public record RunRequest(LocalDate asOf) {
    }

    /** Scope: a branch, product or stage (all optional); amount negative to reduce the allowance. */
    public record OverlayRequest(UUID branchId, UUID productId, Integer stage, BigDecimal amount, String reason, LocalDate expiresOn) {
    }

    public record CommentRequest(String comment) {
    }

    public record FlagRequest(UUID loanId, LoanFlag.Kind kind, String reason) {
    }

    /** W-63 1: loans, gross exposure, ECL and coverage per stage. */
    public record StageRow(int stage, int loans, BigDecimal ead, BigDecimal ecl, BigDecimal coveragePercent) {
    }

    /** W-63 2: what changed the allowance since the previous approved run. */
    public record Movement(BigDecimal opening, BigDecimal newLoans, BigDecimal derecognised, BigDecimal stageTransfers,
                           BigDecimal remeasurement, BigDecimal overlays, BigDecimal closing) {
    }

    /** Loans that moved from one stage to another (from empty = new since the previous run). */
    public record Migration(Integer from, int to, int loans) {
    }

    /** Allowance per branch: what the run requires, what the IFRS book holds, and the posting it makes. */
    public record BranchAllowance(UUID branchId, BigDecimal required, BigDecimal held, BigDecimal change) {
    }

    public record RunView(EclRun run, BigDecimal totalEcl, String previousRunNo, List<StageRow> stages, Movement movement,
                          List<Migration> migration, Settings parametersUsed, List<EclOverlay> overlays, List<BranchAllowance> branches) {
    }

    /** BP-62: loans in a stage at the base run and how many had defaulted (stage 3) by the later run. */
    public record BacktestRow(int stage, UUID productId, int loans, int defaults, BigDecimal observedPercent, BigDecimal predictedPercent) {
    }

    public record Backtest(String baseRunNo, LocalDate baseAsOf, String compareRunNo, LocalDate compareAsOf, int months, List<BacktestRow> rows) {
    }
}
