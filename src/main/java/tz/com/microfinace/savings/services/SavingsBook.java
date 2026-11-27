package tz.com.microfinace.savings.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.*;
import tz.com.microfinace.savings.entities.*;
import tz.com.microfinace.savings.repositories.SavingsAccountRepository;
import tz.com.microfinace.savings.repositories.SavingsHoldRepository;
import tz.com.microfinace.savings.repositories.SavingsSettingsRepository;
import tz.com.microfinace.savings.repositories.SavingsTransactionRepository;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * Moves money on savings accounts. Each business event changes the balance, writes its transaction rows (the main one
 * plus fees and taxes) and posts one balanced journal, all in the caller's transaction, so the account and the ledger
 * never disagree (BP-13 step 4).
 */
@Component
@RequiredArgsConstructor
public class SavingsBook {
    static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    static final String DEFAULT_CASH = "1120", DEFAULT_MOBILE_MONEY = "1140", DEFAULT_BANK = "1130";

    private final SavingsAccountRepository accountRepository;
    private final SavingsTransactionRepository transactionRepository;
    private final SavingsHoldRepository holdRepository;
    private final SavingsSettingsRepository settingsRepository;
    private final PostingService postingService;

    /** One balance movement of an event; the first leg of an event is its main transaction. */
    public record Leg(TransactionType type, Direction direction, BigDecimal amount, String narration) {
    }

    /** A fee as charged: base amount and tax on it. */
    public record Charge(BigDecimal base, BigDecimal tax) {
        static final Charge NONE = new Charge(BigDecimal.ZERO, BigDecimal.ZERO);

        public BigDecimal total() {
            return base.add(tax);
        }
    }

    public record Event(String eventType, String description, Channel channel, LocalDate date, String externalRef, String idempotencyKey,
                        String sourceOfFunds, UUID actorId) {
    }

    /**
     * Applies the legs to the account and posts the journal. Refuses to take the balance below zero.
     * @return the transactions, main first
     */
    public List<SavingsTransaction> apply(SavingsAccount account, Event event, List<Leg> legs, List<PostingService.Line> journal) {
        return apply(account, event, legs, journal, null);
    }

    /** As {@link #apply(SavingsAccount, Event, List, List)}, posting an existing (approved) row as the main transaction. */
    public List<SavingsTransaction> apply(SavingsAccount account, Event event, List<Leg> legs, List<PostingService.Line> journal,
                                          SavingsTransaction existingMain) {
        BigDecimal balance = account.getLedgerBalance();
        List<SavingsTransaction> written = new ArrayList<>();
        for (Leg leg : legs) {
            if (leg.amount().signum() == 0) continue;
            balance = leg.direction() == Direction.CREDIT ? balance.add(leg.amount()) : balance.subtract(leg.amount());
            if (balance.signum() < 0) {
                throw new AfriException("Not enough money in " + account.getAccountNo(), ResponseEnum.VALIDATION_ERROR);
            }
            boolean reuse = written.isEmpty() && existingMain != null;
            SavingsTransaction t = reuse ? existingMain : new SavingsTransaction();
            t.setTenantId(account.getTenantId());
            t.setAccountId(account.getId());
            if (!reuse) {
                t.setTransactionNo(DocumentNumbers.next("ST", no -> transactionRepository.existsByTenantIdAndTransactionNo(account.getTenantId(), no)));
                t.setCreatedBy(event.actorId());
            }
            t.setType(leg.type());
            t.setDirection(leg.direction());
            t.setAmount(leg.amount());
            t.setChannel(event.channel());
            t.setBusinessDate(event.date());
            t.setExternalRef(written.isEmpty() ? event.externalRef() : null);
            t.setIdempotencyKey(written.isEmpty() ? event.idempotencyKey() : null);
            t.setStatus(TransactionStatus.POSTED);
            t.setBalanceAfter(balance);
            t.setParentId(written.isEmpty() ? null : written.get(0).getId());
            t.setNarration(leg.narration());
            t.setSourceOfFunds(written.isEmpty() ? event.sourceOfFunds() : null);
            written.add(transactionRepository.save(t));
        }
        if (written.isEmpty()) {
            return written;
        }
        account.setLedgerBalance(balance);
        accountRepository.save(account);
        UUID journalId = post(account, "SAVINGS:" + written.get(0).getId(), event.eventType(),
                event.description() + " " + account.getAccountNo(), event.date(), journal, event.actorId());
        written.forEach(t -> {
            t.setJournalEntryId(journalId);
            transactionRepository.save(t);
        });
        return written;
    }

    /** Posts a journal that moves no customer balance (accrual true-up, forfeited interest); returns its id, or null when empty. */
    public UUID post(SavingsAccount account, String sourceEventId, String eventType, String description, LocalDate date,
                     List<PostingService.Line> lines, UUID actorId) {
        List<PostingService.Line> nonZero = lines.stream()
                .filter(l -> (l.debit() != null && l.debit().signum() > 0) || (l.credit() != null && l.credit().signum() > 0)).toList();
        if (nonZero.isEmpty()) {
            return null;
        }
        JournalResponse journal = postingService.post(new PostingService.Posting(account.getTenantId(), sourceEventId, eventType, date,
                description, account.getCurrency(), nonZero, actorId));
        return journal.getId();
    }

    // ---------------------------------------------------------------- journal lines

    public PostingService.Line debit(SavingsAccount account, String code, BigDecimal amount) {
        return new PostingService.Line(code, account.getBranchId(), amount, null, account.getProductId(), account.getCustomerId(), null);
    }

    public PostingService.Line credit(SavingsAccount account, String code, BigDecimal amount) {
        return new PostingService.Line(code, account.getBranchId(), null, amount, account.getProductId(), account.getCustomerId(), null);
    }

    /** Fee lines: the customer's savings pay base + tax; the institution earns the base and owes the tax. */
    public List<PostingService.Line> feeLines(SavingsAccount account, VersionResponse v, Charge charge) {
        if (charge.total().signum() == 0) return List.of();
        List<PostingService.Line> lines = new ArrayList<>();
        lines.add(debit(account, gl(v, GlRole.SAVINGS_CONTROL), charge.total()));
        lines.add(credit(account, gl(v, GlRole.FEE_INCOME), charge.base()));
        if (charge.tax().signum() > 0) lines.add(credit(account, gl(v, GlRole.TAX_PAYABLE), charge.tax()).withTaxBase(charge.base()));
        return lines;
    }

    public String gl(VersionResponse v, GlRole role) {
        String code = v.getGlMappings() == null ? null : v.getGlMappings().get(role);
        if (code == null) {
            throw new AfriException("Product " + v.getProductCode() + " version " + v.getVersionNo() + " has no " + role + " account",
                    ResponseEnum.VALIDATION_ERROR);
        }
        return code;
    }

    /** Ledger account of the channel money comes in or goes out through. */
    public String channelAccount(UUID tenantId, Channel channel) {
        SavingsSettings s = settingsRepository.findByTenantId(tenantId).orElse(null);
        return switch (channel) {
            case CASH -> s == null ? DEFAULT_CASH : s.getCashAccountCode();
            case MOBILE_MONEY -> s == null ? DEFAULT_MOBILE_MONEY : s.getMobileMoneyAccountCode();
            case BANK -> s == null ? DEFAULT_BANK : s.getBankAccountCode();
            case SYSTEM -> throw new AfriException("SYSTEM is not a payment channel", ResponseEnum.VALIDATION_ERROR);
            case GROUP_MEETING -> tz.com.microfinace.loans.services.LoanBook.GROUP_MEETING_CLEARING;
            case FIELD_CASH -> tz.com.microfinace.loans.services.LoanBook.FIELD_CASH;
            case AGENT -> tz.com.microfinace.loans.services.LoanBook.AGENT_FLOAT;
            case REMITTANCE -> tz.com.microfinace.loans.services.LoanBook.REMITTANCES_AWAITING;
            case CARD -> tz.com.microfinace.loans.services.LoanBook.CARD_SETTLEMENT;
            case COMPENSATION -> "5480";
        };
    }

    // ---------------------------------------------------------------- balances and fees

    /** Ledger balance less holds, liens, minimum balance and withdrawals waiting for approval; zero when frozen (FR-SAV-03). */
    public BigDecimal available(SavingsAccount account, VersionResponse v, LocalDate on, UUID excludingPendingId) {
        List<SavingsHold> holds = holdRepository.findByAccountIdAndStatus(account.getId(), HoldStatus.ACTIVE).stream()
                .filter(h -> h.isEffective(on)).toList();
        if (holds.stream().anyMatch(h -> h.getType() == HoldType.FREEZE)) {
            return BigDecimal.ZERO;
        }
        BigDecimal held = holds.stream().map(SavingsHold::getAmount).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        // withdrawals waiting for approval, or held by AML monitoring, keep their amount reserved
        BigDecimal pending = java.util.stream.Stream.of(TransactionStatus.PENDING_APPROVAL, TransactionStatus.HELD, TransactionStatus.PENDING_PAYOUT)
                .flatMap(st -> transactionRepository.findByAccountIdAndStatus(account.getId(), st).stream())
                .filter(t -> !t.getId().equals(excludingPendingId)).map(SavingsTransaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal minimum = v.getSavingsTerms() == null || v.getSavingsTerms().getMinBalance() == null ? BigDecimal.ZERO : v.getSavingsTerms().getMinBalance();
        return account.getLedgerBalance().subtract(held).subtract(pending).subtract(minimum).max(BigDecimal.ZERO);
    }

    public BigDecimal held(SavingsAccount account, LocalDate on) {
        return holdRepository.findByAccountIdAndStatus(account.getId(), HoldStatus.ACTIVE).stream().filter(h -> h.isEffective(on))
                .map(SavingsHold::getAmount).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public boolean frozen(SavingsAccount account, LocalDate on) {
        return holdRepository.findByAccountIdAndStatus(account.getId(), HoldStatus.ACTIVE).stream()
                .anyMatch(h -> h.isEffective(on) && h.getType() == HoldType.FREEZE);
    }

    /** The product's fee of that type for a transaction amount (percent fees are on the amount), with tax. */
    public Charge fee(VersionResponse v, FeeType type, BigDecimal amount, String currency) {
        return fee(v, type, amount, currency, null);
    }

    /** The fee as charged on money moving through the channel: a withdrawal fee only on the channels it names. */
    public Charge fee(VersionResponse v, FeeType type, BigDecimal amount, String currency, Channel channel) {
        ProductFee fee = v.getFees() == null ? null : v.getFees().stream().filter(f -> f.getType() == type).findFirst().orElse(null);
        if (fee != null && channel != null && !fee.appliesTo(channel.name())) return Charge.NONE;
        if (fee == null) return Charge.NONE;
        BigDecimal base = fee.getBasis() == FeeBasis.PERCENT
                ? amount.multiply(fee.getValue(), MathContext.DECIMAL64).divide(HUNDRED, MathContext.DECIMAL64) : fee.getValue();
        base = round(base, currency);
        BigDecimal tax = fee.getTaxRate() == null ? BigDecimal.ZERO : round(base.multiply(fee.getTaxRate()).divide(HUNDRED, MathContext.DECIMAL64), currency);
        return new Charge(base, tax);
    }

    public static BigDecimal round(BigDecimal value, String currency) {
        int scale;
        try {
            scale = Math.max(0, Currency.getInstance(currency).getDefaultFractionDigits());
        } catch (IllegalArgumentException e) {
            scale = 2;
        }
        return value.setScale(scale, RoundingMode.HALF_UP);
    }
}
