package tz.com.microfinace.accounting.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.dto.FiscalPeriodResponse;
import tz.com.microfinace.accounting.entities.*;
import tz.com.microfinace.accounting.repositories.AccountTotals;
import tz.com.microfinace.accounting.repositories.FiscalPeriodRepository;
import tz.com.microfinace.accounting.repositories.GlAccountRepository;
import tz.com.microfinace.accounting.repositories.JournalEntryRepository;
import tz.com.microfinace.accounting.repositories.JournalLineRepository;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static tz.com.microfinace.accounting.services.ChartServiceImpl.BEGINNING;
import static tz.com.microfinace.accounting.services.ChartServiceImpl.requireTenant;

@Service
@Slf4j
@RequiredArgsConstructor
public class PeriodServiceImpl implements PeriodService {
    private final FiscalPeriodRepository periodRepository;
    private final JournalEntryRepository entryRepository;
    private final JournalLineRepository lineRepository;
    private final GlAccountRepository accountRepository;
    private final Ledger ledger;
    private final TenantService tenantService;
    private final ApplicationEventPublisher eventPublisher;
    private final List<PeriodCloseCheck> closeChecks;

    @Override
    @Transactional(readOnly = true)
    public List<FiscalPeriodResponse> getPeriods(AuthContext ctx) {
        return periodRepository.findByTenantIdOrderByPeriodDesc(requireTenant(ctx)).stream().map(FiscalPeriodResponse::from).toList();
    }

    @Override
    @Transactional
    public FiscalPeriodResponse close(String period, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        YearMonth month = parse(period);
        if (!month.atEndOfMonth().isBefore(LocalDate.now())) {
            throw new AfriException(month + " has not ended yet", ResponseEnum.VALIDATION_ERROR);
        }
        FiscalPeriod p = periodRepository.findByTenantIdAndPeriod(tenantId, month.toString()).orElseGet(() -> {
            FiscalPeriod fresh = new FiscalPeriod();
            fresh.setTenantId(tenantId);
            fresh.setPeriod(month.toString());
            fresh.setStatus(PeriodStatus.OPEN);
            return fresh;
        });
        if (p.isClosed()) {
            throw new AfriException(month + " is already closed", ResponseEnum.VALIDATION_ERROR);
        }
        List<String> blockers = new ArrayList<>();
        periodRepository.findByTenantIdOrderByPeriodDesc(tenantId).stream()
                .filter(earlier -> earlier.getPeriod().compareTo(month.toString()) < 0 && !earlier.isClosed())
                .map(FiscalPeriod::getPeriod).sorted().findFirst()
                .ifPresent(open -> blockers.add("close " + open + " first"));
        if (entryRepository.existsByTenantIdAndStatusAndBusinessDateBetween(tenantId, JournalStatus.PENDING_APPROVAL, month.atDay(1), month.atEndOfMonth())) {
            blockers.add("journals dated in " + month + " are waiting for approval");
        }
        closeChecks.forEach(check -> check.blockingReason(tenantId, month).ifPresent(blockers::add));
        if (!blockers.isEmpty()) {
            throw new AfriException(month + " cannot be closed: " + String.join("; ", blockers), ResponseEnum.VALIDATION_ERROR);
        }
        p.setCloseCount(p.getCloseCount() + 1);
        p = periodRepository.save(p); // stored first: the year-end posting looks the period up
        if (month.getMonthValue() == fiscalYearEndMonth(tenantId)) {
            p.setYearEndEntryId(postYearEnd(tenantId, month, p.getCloseCount(), ctx.userId()));
        }
        p.setStatus(PeriodStatus.CLOSED);
        p.setClosedBy(ctx.userId());
        p.setClosedAt(LocalDateTime.now());
        periodRepository.save(p);
        eventPublisher.publishEvent(new AccountingEvent(AccountingEvent.Type.PERIOD_CLOSED, tenantId, p.getId(), p.getPeriod(), ctx.userId()));
        log.info("Period {} of tenant {} closed by {}", month, tenantId, ctx.userId());
        return FiscalPeriodResponse.from(p);
    }

    @Override
    @Transactional
    public FiscalPeriodResponse reopen(String period, String reason, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        YearMonth month = parse(period);
        FiscalPeriod p = periodRepository.findByTenantIdAndPeriod(tenantId, month.toString())
                .filter(FiscalPeriod::isClosed)
                .orElseThrow(() -> new AfriException(month + " is not closed", ResponseEnum.VALIDATION_ERROR));
        periodRepository.findByTenantIdOrderByPeriodDesc(tenantId).stream()
                .filter(later -> later.getPeriod().compareTo(month.toString()) > 0 && later.isClosed())
                .findFirst().ifPresent(later -> {
                    throw new AfriException("Reopen " + later.getPeriod() + " first", ResponseEnum.VALIDATION_ERROR);
                });
        if (reason == null || reason.isBlank()) {
            throw new AfriException("Give the reason for reopening " + month, ResponseEnum.VALIDATION_ERROR);
        }
        p.setStatus(PeriodStatus.REOPENED);
        p.setReopenedBy(ctx.userId());
        p.setReopenedAt(LocalDateTime.now());
        p.setReopenReason(reason.trim());
        periodRepository.save(p);
        if (p.getYearEndEntryId() != null) {
            reverseYearEnd(p, ctx.userId());
        }
        log.warn("Period {} of tenant {} reopened by {}: {}", month, tenantId, ctx.userId(), reason);
        return FiscalPeriodResponse.from(p);
    }

    /**
     * Moves every income and expense balance up to the year's last day into retained earnings, branch by branch
     * (BP-37 step 6). Returns the entry id, or null when there is nothing to close.
     */
    private UUID postYearEnd(UUID tenantId, YearMonth month, int closeCount, UUID actorId) {
        LocalDate yearEnd = month.atEndOfMonth();
        Map<UUID, GlAccount> accounts = accountRepository.findByTenantIdOrderByCode(tenantId).stream()
                .collect(Collectors.toMap(GlAccount::getId, Function.identity()));
        GlAccount retained = accountRepository.findByTenantIdAndSystemAccount(tenantId, SystemAccount.RETAINED_EARNINGS)
                .orElseThrow(() -> new AfriException("No retained earnings account is set up", ResponseEnum.VALIDATION_ERROR));
        UUID entryId = null;
        // each book closes its own result: the entries in every book, then the IFRS-only and regulatory-only ones (BP-54)
        for (Book book : Book.values()) {
            List<AccountTotals> pl = lineRepository.totals(tenantId, BEGINNING, yearEnd, EnumSet.allOf(JournalSource.class), null, EnumSet.of(book)).stream()
                    .filter(t -> accounts.get(t.accountId()).getType().profitAndLoss() && t.net().signum() != 0).toList();
            for (Map.Entry<String, List<AccountTotals>> byCurrency : pl.stream().collect(Collectors.groupingBy(AccountTotals::currency, TreeMap::new, Collectors.toList())).entrySet()) {
                List<Ledger.LineInput> lines = new ArrayList<>();
                Map<UUID, BigDecimal> resultByBranch = new TreeMap<>();
                for (AccountTotals t : byCurrency.getValue()) {
                    BigDecimal net = t.net(); // debit minus credit; reverse it to bring the account to zero
                    lines.add(line(accounts.get(t.accountId()).getCode(), t.orgUnitId(), net.negate(), "Year-end close"));
                    resultByBranch.merge(t.orgUnitId(), net, BigDecimal::add);
                }
                resultByBranch.forEach((branch, net) -> {
                    if (net.signum() != 0) lines.add(line(retained.getCode(), branch, net, "Result for the year"));
                });
                JournalEntry entry = ledger.create(new Ledger.EntryInput(tenantId, JournalSource.YEAR_END, "YEAR_END_CLOSE",
                        "YEAR_END:" + month + ":" + closeCount + ":" + byCurrency.getKey() + (book == Book.ALL ? "" : ":" + book),
                        yearEnd, "Year-end close " + month + (book == Book.ALL ? "" : " (" + book + " book)"),
                        byCurrency.getKey(), lines, null, null, null, book), JournalStatus.POSTED, actorId);
                entryId = entryId == null ? entry.getId() : entryId;
            }
        }
        return entryId;
    }

    /** Undoes the year-end entries of a reopened period, so they are recalculated when it closes again. */
    private void reverseYearEnd(FiscalPeriod p, UUID actorId) {
        String prefix = "YEAR_END:" + p.getPeriod() + ":" + p.getCloseCount() + ":";
        YearMonth month = YearMonth.parse(p.getPeriod());
        List<JournalEntry> yearEnd = entryRepository.search(p.getTenantId(), JournalStatus.POSTED, JournalSource.YEAR_END,
                month.atEndOfMonth(), month.atEndOfMonth(), org.springframework.data.domain.Pageable.unpaged()).getContent().stream()
                .filter(e -> e.getSourceEventId() != null && e.getSourceEventId().startsWith(prefix) && e.getReversedById() == null).toList();
        for (JournalEntry original : yearEnd) {
            List<Ledger.LineInput> mirror = ledger.linesOf(original).stream()
                    .map(l -> l.mirrored("Period reopened")).toList();
            JournalEntry reversal = ledger.create(new Ledger.EntryInput(p.getTenantId(), JournalSource.REVERSAL, "YEAR_END_CLOSE",
                    original.getSourceEventId() + ":REVERSED", original.getBusinessDate(), "Reversal of " + original.getEntryNo() + " (period reopened)",
                    original.getCurrency(), mirror, original.getId(), p.getReopenReason(), null, original.getBook()), JournalStatus.POSTED, actorId);
            original.setReversedById(reversal.getId());
            entryRepository.save(original);
        }
        p.setYearEndEntryId(null);
        periodRepository.save(p);
    }

    private int fiscalYearEndMonth(UUID tenantId) {
        Integer start = null;
        try {
            start = tenantService.getSettings(tenantId).getFiscalYearStartMonth();
        } catch (AfriException e) {
            // no settings: calendar year
        }
        int s = start == null || start < 1 || start > 12 ? 1 : start;
        return s == 1 ? 12 : s - 1;
    }

    private static Ledger.LineInput line(String code, UUID branch, BigDecimal signedDebit, String narration) {
        return signedDebit.signum() >= 0
                ? new Ledger.LineInput(code, branch, signedDebit, null, null, null, narration)
                : new Ledger.LineInput(code, branch, null, signedDebit.negate(), null, null, narration);
    }

    private static YearMonth parse(String period) {
        try {
            return YearMonth.parse(period);
        } catch (DateTimeParseException | NullPointerException e) {
            throw new AfriException("Give the period as yyyy-MM, e.g. 2026-10", ResponseEnum.VALIDATION_ERROR);
        }
    }
}
