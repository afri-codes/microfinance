package tz.com.microfinace.savings.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.entities.InterestBalanceBasis;
import tz.com.microfinace.product.entities.InterestPostingFrequency;
import tz.com.microfinace.product.entities.SavingsTerms;
import tz.com.microfinace.savings.entities.*;
import tz.com.microfinace.savings.repositories.SavingsInterestAccrualRepository;
import tz.com.microfinace.savings.repositories.SavingsTransactionRepository;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static tz.com.microfinace.savings.services.SavingsBook.HUNDRED;
import static tz.com.microfinace.savings.services.SavingsBook.round;

/**
 * Savings interest (BP-15, FR-SAV-05): accrued per day on the end-of-day balance (or per month on the lowest balance
 * of the month), credited on the posting dates less withholding tax. The ledger's interest payable follows the
 * accounts' rounded accrued interest.
 */
@Component
@RequiredArgsConstructor
public class SavingsInterest {
    private static final BigDecimal DAYS_IN_YEAR = BigDecimal.valueOf(365);

    private final SavingsInterestAccrualRepository accrualRepository;
    private final SavingsTransactionRepository transactionRepository;
    private final SavingsBook book;

    /** Accrues one day; returns true if an amount was accrued. */
    public boolean accrue(SavingsAccount account, VersionResponse v, LocalDate day) {
        SavingsTerms t = v.getSavingsTerms();
        account.setLastAccrualDate(day);
        if (t == null || t.getInterestRate() == null || t.getInterestRate().signum() == 0
                || accrualRepository.existsByAccountIdAndAccrualDate(account.getId(), day)) {
            return false;
        }
        BigDecimal balance;
        int days;
        if (t.getInterestBalanceBasis() == InterestBalanceBasis.MINIMUM_MONTHLY_BALANCE) {
            YearMonth month = YearMonth.from(day);
            if (!day.equals(month.atEndOfMonth())) {
                return false; // computed once, on the month's last day
            }
            LocalDate first = month.atDay(1).isBefore(account.getOpenedOn()) ? account.getOpenedOn() : month.atDay(1);
            balance = null;
            for (LocalDate d = first; !d.isAfter(day); d = d.plusDays(1)) {
                BigDecimal b = balanceAtEndOf(account, d);
                balance = balance == null ? b : balance.min(b);
            }
            days = (int) (day.toEpochDay() - first.toEpochDay() + 1);
        } else {
            // daily and average daily balance give the same interest when accrued every day
            balance = balanceAtEndOf(account, day);
            days = 1;
        }
        if (balance == null || balance.signum() <= 0) {
            return false;
        }
        BigDecimal amount = balance.multiply(t.getInterestRate(), MathContext.DECIMAL64).divide(HUNDRED, MathContext.DECIMAL64)
                .multiply(BigDecimal.valueOf(days)).divide(DAYS_IN_YEAR, MathContext.DECIMAL64).setScale(6, java.math.RoundingMode.HALF_UP);
        SavingsInterestAccrual accrual = new SavingsInterestAccrual();
        accrual.setTenantId(account.getTenantId());
        accrual.setAccountId(account.getId());
        accrual.setAccrualDate(day);
        accrual.setBalance(balance);
        accrual.setRate(t.getInterestRate());
        accrual.setDays(days);
        accrual.setAmount(amount);
        accrualRepository.save(accrual);
        account.setAccruedInterest(account.getAccruedInterest().add(amount));
        return true;
    }

    /** Interest is credited at the end of each posting period, and on a term account's maturity date. */
    public boolean postingDue(SavingsAccount account, VersionResponse v, LocalDate day) {
        if (account.getMaturityDate() != null && day.equals(account.getMaturityDate())) {
            return true;
        }
        InterestPostingFrequency f = v.getSavingsTerms() == null ? null : v.getSavingsTerms().getInterestPostingFrequency();
        if (f == null || f == InterestPostingFrequency.AT_MATURITY || !day.equals(YearMonth.from(day).atEndOfMonth())) {
            return false;
        }
        return day.getMonthValue() % f.months() == 0;
    }

    /** What the ledger still has to accrue for this account (rounded accrued interest not yet in interest payable). */
    public BigDecimal ledgerGap(SavingsAccount account) {
        return round(account.getAccruedInterest(), account.getCurrency()).subtract(account.getAccruedInLedger());
    }

    /** Brings this account's accrual into the ledger now (before crediting or forfeiting interest). */
    public void trueUp(SavingsAccount account, VersionResponse v, LocalDate date, UUID actorId) {
        BigDecimal gap = ledgerGap(account);
        if (gap.signum() == 0) return;
        book.post(account, "SAVINGS_ACCRUAL:" + account.getId() + ":" + date + ":" + account.getAccruedInLedger().toPlainString(),
                "SAVINGS_INTEREST_ACCRUED", "Interest accrued " + account.getAccountNo(), date, List.of(
                        book.debit(account, book.gl(v, GlRole.INTEREST_EXPENSE), gap.max(BigDecimal.ZERO)),
                        book.credit(account, book.gl(v, GlRole.INTEREST_PAYABLE), gap.max(BigDecimal.ZERO))), actorId);
        account.setAccruedInLedger(account.getAccruedInLedger().add(gap));
    }

    /** Credits the accrued interest less withholding tax (Dr Interest payable; Cr Savings; Cr Tax payable). */
    public List<SavingsTransaction> post(SavingsAccount account, VersionResponse v, LocalDate date, UUID actorId) {
        trueUp(account, v, date, actorId);
        BigDecimal interest = account.getAccruedInLedger();
        account.setLastInterestPostedOn(date);
        if (interest.signum() <= 0) {
            return List.of();
        }
        BigDecimal rate = v.getSavingsTerms().getWithholdingTaxRate();
        BigDecimal tax = rate == null ? BigDecimal.ZERO : round(interest.multiply(rate).divide(HUNDRED, MathContext.DECIMAL64), account.getCurrency());
        account.setAccruedInterest(account.getAccruedInterest().subtract(interest)); // the sub-cent remainder carries on
        account.setAccruedInLedger(BigDecimal.ZERO);
        return book.apply(account, new SavingsBook.Event("SAVINGS_INTEREST_POSTED", "Interest credited", Channel.SYSTEM, date, null,
                        "SAVINGS_INTEREST:" + account.getId() + ":" + date, null, actorId),
                List.of(new SavingsBook.Leg(TransactionType.INTEREST, Direction.CREDIT, interest, "Interest"),
                        new SavingsBook.Leg(TransactionType.WITHHOLDING_TAX, Direction.DEBIT, tax, "Withholding tax on interest")),
                List.of(book.debit(account, book.gl(v, GlRole.INTEREST_PAYABLE), interest),
                        book.credit(account, book.gl(v, GlRole.SAVINGS_CONTROL), interest.subtract(tax)),
                        book.credit(account, book.gl(v, GlRole.WITHHOLDING_TAX_PAYABLE), tax).withTaxBase(interest)));
    }

    /** Gives up accrued interest (early break): the ledger's interest payable goes back to interest expense. */
    public BigDecimal forfeit(SavingsAccount account, VersionResponse v, LocalDate date, UUID actorId) {
        trueUp(account, v, date, actorId);
        BigDecimal forfeited = account.getAccruedInLedger();
        book.post(account, "SAVINGS_INTEREST_FORFEITED:" + account.getId() + ":" + date, "SAVINGS_INTEREST_FORFEITED",
                "Interest forfeited on early break " + account.getAccountNo(), date, List.of(
                        book.debit(account, book.gl(v, GlRole.INTEREST_PAYABLE), forfeited),
                        book.credit(account, book.gl(v, GlRole.INTEREST_EXPENSE), forfeited)), actorId);
        account.setAccruedInterest(BigDecimal.ZERO);
        account.setAccruedInLedger(BigDecimal.ZERO);
        return forfeited;
    }

    /** Balance at the end of a day: today's balance less what moved after that day. */
    public BigDecimal balanceAtEndOf(SavingsAccount account, LocalDate day) {
        return account.getLedgerBalance().subtract(transactionRepository.netAfter(account.getId(), day));
    }
}
