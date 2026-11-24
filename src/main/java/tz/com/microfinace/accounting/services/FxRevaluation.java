package tz.com.microfinace.accounting.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.accounting.entities.AccountType;
import tz.com.microfinace.accounting.entities.GlAccount;
import tz.com.microfinace.accounting.entities.JournalSource;
import tz.com.microfinace.accounting.repositories.AccountTotals;
import tz.com.microfinace.accounting.repositories.GlAccountRepository;
import tz.com.microfinace.accounting.repositories.JournalLineRepository;
import tz.com.microfinace.fxReference.services.FxRates;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * FX revaluation (BP-53 step 4, IAS 21): foreign-currency monetary balances (assets and liabilities) are restated at
 * the day's published rate. The difference is a base-only adjustment of the balance, offset per branch against FX gains
 * or losses. Income, expense and equity stay at their transaction rates. One journal per day; running it again changes nothing.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FxRevaluation {
    private static final LocalDate BEGINNING = LocalDate.of(1900, 1, 1);
    private static final Set<AccountType> MONETARY = EnumSet.of(AccountType.ASSET, AccountType.LIABILITY);

    private final JournalLineRepository lineRepository;
    private final GlAccountRepository accountRepository;
    private final GlAccountDirectory glAccountDirectory;
    private final PostingService postingService;
    private final Ledger ledger;
    private final FxRates fxRates;

    /** @return what was done, or null when the institution holds no foreign-currency balances */
    @Transactional
    public String revalue(UUID tenantId, LocalDate date, UUID actorId) {
        String base = ledger.baseCurrency(tenantId);
        List<AccountTotals> foreign = lineRepository.totals(tenantId, BEGINNING, date, EnumSet.allOf(JournalSource.class), null, EnumSet.of(Book.ALL)).stream() // single-book entries are base-currency adjustments
                .filter(t -> !t.currency().equals(base)).toList();
        if (foreign.isEmpty()) return null;
        Map<UUID, GlAccount> accounts = accountRepository.findAllById(foreign.stream().map(AccountTotals::accountId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(GlAccount::getId, Function.identity()));
        int scale = Ledger.scale(base);
        List<PostingService.Line> lines = new ArrayList<>();
        Map<UUID, BigDecimal> byBranch = new LinkedHashMap<>();
        for (AccountTotals t : foreign) {
            GlAccount account = accounts.get(t.accountId());
            if (account == null || !MONETARY.contains(account.getType())) continue;
            BigDecimal rate = fxRates.mid(date, t.currency(), base);
            BigDecimal diff = t.currencyNet().multiply(rate).setScale(scale, RoundingMode.HALF_UP).subtract(t.net());
            if (diff.signum() == 0) continue;
            lines.add(new PostingService.Line(account.getCode(), t.orgUnitId(), null, null, null, null,
                    "FX revaluation " + t.currency() + " at " + rate.stripTrailingZeros().toPlainString(), t.currency(),
                    diff.signum() > 0 ? diff : null, diff.signum() < 0 ? diff.negate() : null));
            byBranch.merge(t.orgUnitId(), diff, BigDecimal::add);
        }
        if (lines.isEmpty()) return "Foreign-currency balances already at the day's rates";
        FxRates.RevaluationAccounts gl = fxRates.revaluationAccounts(tenantId);
        glAccountDirectory.ensureDefaultAccount(tenantId, gl.gain(), actorId);
        glAccountDirectory.ensureDefaultAccount(tenantId, gl.loss(), actorId);
        BigDecimal gains = BigDecimal.ZERO, losses = BigDecimal.ZERO;
        for (Map.Entry<UUID, BigDecimal> e : byBranch.entrySet()) {
            if (e.getValue().signum() > 0) {
                lines.add(PostingService.Line.credit(gl.gain(), e.getKey(), e.getValue()));
                gains = gains.add(e.getValue());
            } else if (e.getValue().signum() < 0) {
                lines.add(PostingService.Line.debit(gl.loss(), e.getKey(), e.getValue().negate()));
                losses = losses.add(e.getValue().negate());
            }
        }
        JournalResponse j = postingService.post(new PostingService.Posting(tenantId, "FX_REVALUATION:" + date, "FX_REVALUATION", date,
                "FX revaluation " + date, base, lines, actorId));
        log.info("FX_REVALUATION_POSTED {} for tenant {}: gains {}, losses {}", j.getEntryNo(), tenantId, gains, losses);
        return "Revalued " + (lines.size() - byBranch.size()) + " balance(s): gains " + gains.toPlainString() + ", losses " + losses.toPlainString()
                + " " + base + " (" + j.getEntryNo() + ")";
    }
}
