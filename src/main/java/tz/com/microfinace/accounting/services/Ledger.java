package tz.com.microfinace.accounting.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tz.com.microfinace.accounting.dto.JournalLineResponse;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.entities.*;
import tz.com.microfinace.accounting.repositories.FiscalPeriodRepository;
import tz.com.microfinace.accounting.repositories.GlAccountRepository;
import tz.com.microfinace.accounting.repositories.JournalEntryRepository;
import tz.com.microfinace.accounting.repositories.JournalLineRepository;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Writes journal entries. Every entry is checked before it is stored: at least two lines, each a debit or a credit,
 * active posting accounts in the entry's currency, active branches, and debits equal to credits. Nothing is posted
 * into a closed period. Callers own the transaction.
 */
@Component
@RequiredArgsConstructor
public class Ledger {
    private final GlAccountRepository accountRepository;
    private final JournalEntryRepository entryRepository;
    private final JournalLineRepository lineRepository;
    private final FiscalPeriodRepository periodRepository;
    private final OrgUnitDirectory orgUnitDirectory;
    private final TenantService tenantService;
    private final ApplicationEventPublisher eventPublisher;
    private final tz.com.microfinace.fxReference.services.FxRates fxRates;

    /**
     * A journal line. {@code currency} null = the entry's currency. {@code baseDebit}/{@code baseCredit} null = converted
     * at the day's published rate; given explicitly by FX revaluation (no amount in the line's currency, only in base).
     */
    public record LineInput(String accountCode, UUID orgUnitId, BigDecimal debit, BigDecimal credit, UUID productId, UUID customerId,
                            String narration, String currency, BigDecimal baseDebit, BigDecimal baseCredit, BigDecimal taxBase) {
        public LineInput(String accountCode, UUID orgUnitId, BigDecimal debit, BigDecimal credit, UUID productId, UUID customerId,
                         String narration, String currency, BigDecimal baseDebit, BigDecimal baseCredit) {
            this(accountCode, orgUnitId, debit, credit, productId, customerId, narration, currency, baseDebit, baseCredit, null);
        }

        public LineInput(String accountCode, UUID orgUnitId, BigDecimal debit, BigDecimal credit, UUID productId, UUID customerId, String narration) {
            this(accountCode, orgUnitId, debit, credit, productId, customerId, narration, null, null, null);
        }

        /** The mirror line (debit and credit swapped, in both currencies), for reversals. */
        public LineInput mirrored(String narration) {
            return new LineInput(accountCode, orgUnitId, credit, debit, productId, customerId, narration == null ? this.narration : narration, currency,
                    baseCredit, baseDebit, taxBase);
        }
    }

    /** A line with its currency and base amounts settled. */
    private record Priced(LineInput in, String currency, BigDecimal debit, BigDecimal credit, BigDecimal baseDebit, BigDecimal baseCredit,
                          BigDecimal rate) {
    }

    public record EntryInput(UUID tenantId, JournalSource source, String eventType, String sourceEventId, LocalDate businessDate,
                             String description, String currency, List<LineInput> lines, UUID reversalOfId, String reason,
                             UUID supportingDocumentId, Book book) {
        /** In every book. */
        public EntryInput(UUID tenantId, JournalSource source, String eventType, String sourceEventId, LocalDate businessDate,
                          String description, String currency, List<LineInput> lines, UUID reversalOfId, String reason,
                          UUID supportingDocumentId) {
            this(tenantId, source, eventType, sourceEventId, businessDate, description, currency, lines, reversalOfId, reason, supportingDocumentId, Book.ALL);
        }
    }

    /** Stores a checked entry; POSTED entries need an open period, PENDING_APPROVAL ones are re-checked when approved. */
    public JournalEntry create(EntryInput in, JournalStatus status, UUID actorId) {
        String currency = in.currency() != null ? in.currency() : baseCurrency(in.tenantId());
        Map<String, GlAccount> accounts = checkLines(in.tenantId(), currency, in.lines());
        List<Priced> priced = price(in.tenantId(), currency, in.businessDate(), in.lines());
        requireOpen(in.tenantId(), in.businessDate());
        JournalEntry entry = new JournalEntry();
        entry.setTenantId(in.tenantId());
        entry.setEntryNo(DocumentNumbers.next("JV", no -> entryRepository.existsByTenantIdAndEntryNo(in.tenantId(), no)));
        entry.setBusinessDate(in.businessDate());
        entry.setValueDate(in.businessDate());
        entry.setDescription(in.description());
        entry.setSource(in.source());
        entry.setEventType(in.eventType());
        entry.setSourceEventId(in.sourceEventId());
        entry.setStatus(status);
        entry.setCurrency(currency);
        entry.setBook(in.book() == null ? Book.ALL : in.book());
        entry.setReversalOfId(in.reversalOfId());
        entry.setReason(in.reason());
        entry.setSupportingDocumentId(in.supportingDocumentId());
        entry.setCreatedBy(actorId);
        if (status == JournalStatus.POSTED) {
            entry.setPostedAt(LocalDateTime.now());
        }
        entry = entryRepository.save(entry);
        int no = 1;
        for (Priced p : priced) {
            LineInput l = p.in();
            JournalLine line = new JournalLine();
            line.setTenantId(in.tenantId());
            line.setEntryId(entry.getId());
            line.setLineNo(no++);
            line.setGlAccountId(accounts.get(l.accountCode().trim().toUpperCase(Locale.ROOT)).getId());
            line.setOrgUnitId(l.orgUnitId());
            line.setCurrency(p.currency());
            line.setDebit(p.debit());
            line.setCredit(p.credit());
            line.setBaseDebit(p.baseDebit());
            line.setBaseCredit(p.baseCredit());
            line.setFxRate(p.rate());
            line.setBusinessDate(in.businessDate());
            line.setProductId(l.productId());
            line.setCustomerId(l.customerId());
            line.setNarration(l.narration());
            line.setTaxBase(l.taxBase());
            line.setCreatedBy(actorId);
            lineRepository.save(line);
        }
        if (status == JournalStatus.POSTED) {
            published(entry, actorId);
        }
        return entry;
    }

    /** Posts an approved entry, checking accounts and period again: either may have changed while it waited. */
    public void postPending(JournalEntry entry, UUID approverId) {
        List<LineInput> lines = linesOf(entry);
        checkLines(entry.getTenantId(), entry.getCurrency(), lines);
        requireOpen(entry.getTenantId(), entry.getBusinessDate());
        LocalDateTime now = LocalDateTime.now();
        entry.setStatus(JournalStatus.POSTED);
        entry.setApprovedBy(approverId);
        entry.setApprovedAt(now);
        entry.setPostedAt(now);
        entryRepository.save(entry);
        published(entry, approverId);
    }

    /** The entry's lines as inputs, with account codes (used for re-checks and to mirror an entry). */
    public List<LineInput> linesOf(JournalEntry entry) {
        List<JournalLine> lines = lineRepository.findByEntryIdOrderByLineNo(entry.getId());
        Map<UUID, GlAccount> accounts = accountRepository.findAllById(lines.stream().map(JournalLine::getGlAccountId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(GlAccount::getId, Function.identity()));
        return lines.stream().map(l -> new LineInput(accounts.get(l.getGlAccountId()).getCode(), l.getOrgUnitId(), l.getDebit(), l.getCredit(),
                l.getProductId(), l.getCustomerId(), l.getNarration(), l.getCurrency(), l.getBaseDebit(), l.getBaseCredit(), l.getTaxBase())).toList();
    }

    /** Refuses a date in a closed period; records the month as open the first time it is posted to. */
    public void requireOpen(UUID tenantId, LocalDate date) {
        String period = YearMonth.from(date).toString();
        FiscalPeriod p = periodRepository.findByTenantIdAndPeriod(tenantId, period).orElse(null);
        if (p == null) {
            p = new FiscalPeriod();
            p.setTenantId(tenantId);
            p.setPeriod(period);
            p.setStatus(PeriodStatus.OPEN);
            periodRepository.save(p);
        } else if (p.isClosed()) {
            throw new AfriException("Period " + period + " is closed; post in an open period", ResponseEnum.VALIDATION_ERROR);
        }
    }

    public String baseCurrency(UUID tenantId) {
        try {
            String currency = tenantService.getSettings(tenantId).getBaseCurrency();
            if (currency != null) return currency;
        } catch (AfriException e) {
            // settings not set up yet
        }
        throw new AfriException("The institution has no base currency set", ResponseEnum.VALIDATION_ERROR);
    }

    public JournalResponse toResponse(JournalEntry e) {
        List<JournalLine> lines = lineRepository.findByEntryIdOrderByLineNo(e.getId());
        Map<UUID, GlAccount> accounts = accountRepository.findAllById(lines.stream().map(JournalLine::getGlAccountId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(GlAccount::getId, Function.identity()));
        List<JournalLineResponse> out = lines.stream().map(l -> {
            GlAccount a = accounts.get(l.getGlAccountId());
            return new JournalLineResponse(l.getLineNo(), a.getCode(), a.getName(), l.getOrgUnitId(), l.getDebit(), l.getCredit(),
                    l.getProductId(), l.getCustomerId(), l.getNarration());
        }).toList();
        BigDecimal debit = lines.stream().map(JournalLine::getDebit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credit = lines.stream().map(JournalLine::getCredit).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new JournalResponse(e.getId(), e.getEntryNo(), e.getBusinessDate(), e.getValueDate(), e.getDescription(), e.getSource(),
                e.getEventType(), e.getSourceEventId(), e.getStatus(), e.getCurrency(), debit, credit, e.getReversalOfId(), e.getReversedById(),
                e.getReason(), e.getSupportingDocumentId(), e.getCreatedBy(), e.getCreatedAt(), e.getApprovedBy(), e.getApprovedAt(),
                e.getPostedAt(), e.getReviewComment(), out, e.getBook());
    }

    private Map<String, GlAccount> checkLines(UUID tenantId, String currency, List<LineInput> lines) {
        if (lines == null || lines.size() < 2) {
            throw new AfriException("A journal needs at least two lines", ResponseEnum.VALIDATION_ERROR);
        }
        Set<String> codes = lines.stream().map(l -> l.accountCode() == null ? "" : l.accountCode().trim().toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());
        Map<String, GlAccount> accounts = accountRepository.findByTenantIdAndCodeIn(tenantId, codes).stream()
                .collect(Collectors.toMap(a -> a.getCode().toUpperCase(Locale.ROOT), Function.identity()));
        int scale = scale(currency);
        List<String> errors = new ArrayList<>();
        BigDecimal debits = BigDecimal.ZERO, credits = BigDecimal.ZERO;
        int no = 0;
        for (LineInput l : lines) {
            no++;
            String lineCurrency = l.currency() != null ? l.currency() : currency;
            int lineScale = l.currency() != null ? scale(lineCurrency) : scale;
            BigDecimal debit = orZero(l.debit()), credit = orZero(l.credit());
            boolean baseOnly = debit.signum() == 0 && credit.signum() == 0 && (orZero(l.baseDebit()).signum() > 0) != (orZero(l.baseCredit()).signum() > 0);
            if (debit.signum() < 0 || credit.signum() < 0 || (!baseOnly && (debit.signum() > 0) == (credit.signum() > 0))) {
                errors.add("Line " + no + ": give either a debit or a credit");
            }
            if (debit.stripTrailingZeros().scale() > lineScale || credit.stripTrailingZeros().scale() > lineScale) {
                errors.add("Line " + no + ": " + lineCurrency + " amounts have at most " + lineScale + " decimals");
            }
            GlAccount account = accounts.get(l.accountCode() == null ? "" : l.accountCode().trim().toUpperCase(Locale.ROOT));
            if (account == null) {
                errors.add("Line " + no + ": account " + l.accountCode() + " does not exist");
            } else if (account.isHeader()) {
                errors.add("Line " + no + ": " + account.getCode() + " is a header account; post to one of its sub-accounts");
            } else if (!account.isActive()) {
                errors.add("Line " + no + ": account " + account.getCode() + " is inactive");
            } else if (account.getCurrency() != null && !account.getCurrency().equals(l.currency() != null ? l.currency() : currency)) {
                errors.add("Line " + no + ": account " + account.getCode() + " is kept in " + account.getCurrency());
            }
            if (l.orgUnitId() == null) {
                errors.add("Line " + no + ": give the branch");
            }
            debits = debits.add(debit);
            credits = credits.add(credit);
        }
        boolean oneCurrency = lines.stream().allMatch(l -> l.currency() == null || l.currency().equals(currency))
                && lines.stream().noneMatch(l -> l.baseDebit() != null || l.baseCredit() != null);
        if (errors.isEmpty() && oneCurrency && debits.compareTo(credits) != 0) {
            errors.add("Debits (" + debits.toPlainString() + ") do not equal credits (" + credits.toPlainString() + ")");
        }
        if (!errors.isEmpty()) {
            throw new AfriException(String.join("; ", errors), ResponseEnum.VALIDATION_ERROR);
        }
        lines.stream().map(LineInput::orgUnitId).distinct().forEach(unit -> orgUnitDirectory.requireActiveUnit(tenantId, unit));
        return accounts;
    }

    /**
     * Base-currency amounts of each line (IAS 21): base-currency lines as they are, others at the day's published mid
     * rate unless given. The journal must balance in the base currency; a rounding difference of up to one minor unit
     * per converted line is put on the largest converted line.
     */
    private List<Priced> price(UUID tenantId, String entryCurrency, LocalDate date, List<LineInput> lines) {
        String base = baseCurrency(tenantId);
        int baseScale = scale(base);
        Map<String, BigDecimal> rates = new HashMap<>();
        List<Priced> out = new ArrayList<>();
        for (LineInput l : lines) {
            String ccy = l.currency() != null ? l.currency() : entryCurrency;
            BigDecimal debit = orZero(l.debit()), credit = orZero(l.credit());
            if (l.baseDebit() != null || l.baseCredit() != null) {
                out.add(new Priced(l, ccy, debit, credit, orZero(l.baseDebit()), orZero(l.baseCredit()), null));
            } else if (ccy.equals(base)) {
                out.add(new Priced(l, ccy, debit, credit, debit, credit, null));
            } else {
                BigDecimal rate = rates.computeIfAbsent(ccy, c -> fxRates.mid(date, c, base));
                out.add(new Priced(l, ccy, debit, credit, debit.multiply(rate).setScale(baseScale, RoundingMode.HALF_UP),
                        credit.multiply(rate).setScale(baseScale, RoundingMode.HALF_UP), rate));
            }
        }
        BigDecimal diff = out.stream().map(p -> p.baseDebit().subtract(p.baseCredit())).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (diff.signum() != 0) {
            long converted = out.stream().filter(p -> p.rate() != null).count();
            BigDecimal tolerance = BigDecimal.ONE.movePointLeft(baseScale).multiply(BigDecimal.valueOf(converted));
            if (converted == 0 || diff.abs().compareTo(tolerance) > 0) {
                throw new AfriException("The journal does not balance in " + base + " (difference " + diff.toPlainString() + ")", ResponseEnum.VALIDATION_ERROR);
            }
            Priced largest = out.stream().filter(p -> p.rate() != null).max(Comparator.comparing(p -> p.baseDebit().add(p.baseCredit()))).orElseThrow();
            Priced fixed = largest.baseDebit().signum() > 0
                    ? new Priced(largest.in(), largest.currency(), largest.debit(), largest.credit(), largest.baseDebit().subtract(diff), largest.baseCredit(), largest.rate())
                    : new Priced(largest.in(), largest.currency(), largest.debit(), largest.credit(), largest.baseDebit(), largest.baseCredit().add(diff), largest.rate());
            out.set(out.indexOf(largest), fixed);
        }
        return out;
    }

    private void published(JournalEntry entry, UUID actorId) {
        eventPublisher.publishEvent(new AccountingEvent(AccountingEvent.Type.JOURNAL_POSTED, entry.getTenantId(), entry.getId(),
                entry.getEntryNo(), actorId));
    }

    static int scale(String currency) {
        try {
            return Math.max(0, Currency.getInstance(currency).getDefaultFractionDigits());
        } catch (IllegalArgumentException e) {
            return 2;
        }
    }

    static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
