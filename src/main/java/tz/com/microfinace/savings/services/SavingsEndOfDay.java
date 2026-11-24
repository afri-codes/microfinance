package tz.com.microfinace.savings.services;

import org.springframework.beans.factory.annotation.Value;
import tz.com.microfinace.common.ParallelBatches;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.FeeType;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.savings.dto.EndOfDayResult;
import tz.com.microfinace.savings.entities.*;
import tz.com.microfinace.savings.repositories.SavingsAccountRepository;
import tz.com.microfinace.savings.repositories.SavingsHoldRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/**
 * Savings end-of-day for one institution and one completed business date (BP-15, BP-16): interest accrual (catching up
 * missed days), interest crediting, term maturity, monthly maintenance fees, dormancy and hold expiry. Running a date
 * twice changes nothing. Each account runs in its own transaction, so one failing account does not stop the others.
 */
@Service
@Slf4j
public class SavingsEndOfDay {
    static final int BATCH = 50;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;
    private final SavingsAccountRepository accountRepository;
    private final SavingsHoldRepository holdRepository;
    private final SavingsInterest interest;
    private final SavingsBook book;
    private final ProductCatalog productCatalog;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate perAccount;
    private int parallelism = 1;

    public SavingsEndOfDay(SavingsAccountRepository accountRepository, SavingsHoldRepository holdRepository, SavingsInterest interest,
                           SavingsBook book, ProductCatalog productCatalog, ApplicationEventPublisher eventPublisher,
                           PlatformTransactionManager transactionManager) {
        this.accountRepository = accountRepository;
        this.holdRepository = holdRepository;
        this.interest = interest;
        this.book = book;
        this.productCatalog = productCatalog;
        this.eventPublisher = eventPublisher;
        this.perAccount = new TransactionTemplate(transactionManager);
        this.perAccount.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Batches worked at the same time (eod.parallelism); 1 runs them one after the other. */
    @Value("${eod.parallelism:4}")
    public void setParallelism(int parallelism) {
        this.parallelism = Math.max(1, parallelism);
    }

    /** Ledger accrual still to post, per branch and pair of accounts (one journal each, BP-15 "Dr Interest expense; Cr Interest payable"). */
    private record AccrualKey(UUID branchId, String expenseCode, String payableCode) {
    }

    public EndOfDayResult run(UUID tenantId, LocalDate date, UUID actorId) {
        EndOfDayResult result = new EndOfDayResult();
        result.setDate(date);
        Map<UUID, VersionResponse> versions = new ConcurrentHashMap<>();
        List<SavingsAccount> accounts = accountRepository.findByTenantIdAndStatusInOrderByAccountNo(tenantId,
                EnumSet.of(SavingsAccountStatus.ACTIVE, SavingsAccountStatus.DORMANT));
        // 50 accounts per transaction, fewer commits, several batches at a time (accounts do not depend on each other);
        // a batch that fails is redone one account at a time, so one bad account still cannot stop the others
        ParallelBatches.run(accounts, BATCH, parallelism, batch -> {
            EndOfDayResult part = new EndOfDayResult();
            try {
                perAccount.executeWithoutResult(status -> batch.forEach(a -> {
                    processAccount(a.getId(), date, actorId, versions, part);
                    // written out and let go: a session holding the whole batch is dirty-checked before every query
                    entityManager.flush();
                    entityManager.clear();
                }));
                synchronized (result) {
                    result.add(part);
                }
            } catch (RuntimeException batchFailed) {
                for (SavingsAccount listed : batch) {
                    EndOfDayResult one = new EndOfDayResult();
                    try {
                        perAccount.executeWithoutResult(status -> processAccount(listed.getId(), date, actorId, versions, one));
                        synchronized (result) {
                            result.add(one);
                        }
                    } catch (RuntimeException e) {
                        log.error("Savings end-of-day {} failed for account {}: {}", date, listed.getAccountNo(), e.getMessage());
                        synchronized (result) {
                            result.getErrors().add(listed.getAccountNo() + ": " + e.getMessage());
                        }
                    }
                }
            }
        });
        // the accounts listed above may still sit in this thread's session (a request keeps one open) at the versions
        // they had before the batches changed them on other threads: let them go so what follows reads them afresh
        entityManager.clear();
        try {
            perAccount.executeWithoutResult(status -> postLedgerAccruals(tenantId, date, actorId, versions));
        } catch (RuntimeException e) {
            log.error("Savings accrual journal for {} failed: {}", date, e.getMessage());
            result.getErrors().add("Accrual journal: " + e.getMessage());
        }
        perAccount.executeWithoutResult(status -> holdRepository.findByTenantIdAndStatusAndExpiresOnBefore(tenantId, HoldStatus.ACTIVE, date.plusDays(1))
                .forEach(h -> {
                    h.setStatus(HoldStatus.EXPIRED);
                    holdRepository.save(h);
                    result.setHoldsExpired(result.getHoldsExpired() + 1);
                }));
        log.info("Savings end-of-day {} for tenant {}: {}", date, tenantId, result);
        return result;
    }

    private void processAccount(UUID accountId, LocalDate date, UUID actorId, Map<UUID, VersionResponse> versions, EndOfDayResult result) {
        SavingsAccount account = accountRepository.findById(accountId).orElseThrow();
        VersionResponse v = versions.computeIfAbsent(account.getProductVersionId(), id -> productCatalog.getVersion(account.getTenantId(), id));
        LocalDate from = account.getLastAccrualDate() == null ? account.getOpenedOn() : account.getLastAccrualDate().plusDays(1);
        boolean accrued = false;
        for (LocalDate day = from; !day.isAfter(date); day = day.plusDays(1)) {
            accrued |= interest.accrue(account, v, day);
            if (interest.postingDue(account, v, day)) {
                if (!interest.post(account, v, day, actorId).isEmpty()) {
                    result.setInterestPostings(result.getInterestPostings() + 1);
                    eventPublisher.publishEvent(new SavingsEvent(SavingsEvent.Type.SAVINGS_INTEREST_POSTED, account.getTenantId(), account.getId(),
                            account.getAccountNo(), account.getCustomerId(), null, actorId));
                }
            }
            if (account.getMaturityDate() != null && day.equals(account.getMaturityDate())) {
                mature(account, day);
                result.setMatured(result.getMatured() + 1);
            }
            if (day.equals(YearMonth.from(day).atEndOfMonth()) && chargeMaintenance(account, v, day, actorId)) {
                result.setMaintenanceFees(result.getMaintenanceFees() + 1);
            }
        }
        if (accrued) {
            result.setAccountsAccrued(result.getAccountsAccrued() + 1);
        }
        if (becomesDormant(account, v, date)) {
            account.setStatus(SavingsAccountStatus.DORMANT);
            account.setDormantSince(date);
            result.setMadeDormant(result.getMadeDormant() + 1);
            eventPublisher.publishEvent(new SavingsEvent(SavingsEvent.Type.ACCOUNT_DORMANT, account.getTenantId(), account.getId(),
                    account.getAccountNo(), account.getCustomerId(), null, actorId));
        }
        accountRepository.save(account);
    }

    /** RENEW starts a new term on the balance including the interest just credited; RELEASE makes the money withdrawable. */
    private void mature(SavingsAccount account, LocalDate day) {
        if (account.getMaturityInstruction() == MaturityInstruction.RENEW && account.getTermMonths() != null) {
            account.setMaturityDate(day.plusMonths(account.getTermMonths()));
            log.info("Term deposit {} renewed until {}", account.getAccountNo(), account.getMaturityDate());
        } else {
            log.info("Term deposit {} matured; funds released", account.getAccountNo());
        }
    }

    private boolean chargeMaintenance(SavingsAccount account, VersionResponse v, LocalDate day, UUID actorId) {
        String month = YearMonth.from(day).toString();
        if (month.equals(account.getLastMaintenanceFeeMonth())) return false;
        SavingsBook.Charge fee = book.fee(v, FeeType.MAINTENANCE, account.getLedgerBalance(), account.getCurrency());
        account.setLastMaintenanceFeeMonth(month);
        if (fee.total().signum() == 0 || account.getLedgerBalance().signum() == 0) return false;
        if (fee.total().compareTo(account.getLedgerBalance()) > 0) {
            fee = new SavingsBook.Charge(account.getLedgerBalance(), BigDecimal.ZERO); // never takes the account below zero
        }
        book.apply(account, new SavingsBook.Event("SAVINGS_FEE_CHARGED", "Maintenance fee", Channel.SYSTEM, day, null,
                        "SAVINGS_MAINTENANCE:" + account.getId() + ":" + month, null, actorId),
                List.of(new SavingsBook.Leg(TransactionType.FEE, Direction.DEBIT, fee.total(), "Maintenance fee " + month)),
                book.feeLines(account, v, fee));
        return true;
    }

    /** No customer transaction for the product's dormancy period; term accounts before maturity are not expected to move. */
    private static boolean becomesDormant(SavingsAccount account, VersionResponse v, LocalDate date) {
        Integer months = v.getSavingsTerms() == null ? null : v.getSavingsTerms().getDormancyMonths();
        if (account.getStatus() != SavingsAccountStatus.ACTIVE || months == null || account.isLocked(date)) return false;
        LocalDate last = account.getLastCustomerActivityOn() != null ? account.getLastCustomerActivityOn() : account.getOpenedOn();
        return !last.plusMonths(months).isAfter(date);
    }

    /** One accrual journal per branch and account pair for everything the accounts accrued but the ledger has not. */
    private void postLedgerAccruals(UUID tenantId, LocalDate date, UUID actorId, Map<UUID, VersionResponse> versions) {
        Map<AccrualKey, BigDecimal> totals = new LinkedHashMap<>();
        Map<AccrualKey, List<SavingsAccount>> members = new HashMap<>();
        for (SavingsAccount a : accountRepository.findByTenantIdAndStatusInOrderByAccountNo(tenantId,
                EnumSet.of(SavingsAccountStatus.ACTIVE, SavingsAccountStatus.DORMANT))) {
            BigDecimal gap = interest.ledgerGap(a);
            if (gap.signum() <= 0) continue;
            VersionResponse v = versions.computeIfAbsent(a.getProductVersionId(), id -> productCatalog.getVersion(tenantId, id));
            AccrualKey key = new AccrualKey(a.getBranchId(), book.gl(v, GlRole.INTEREST_EXPENSE), book.gl(v, GlRole.INTEREST_PAYABLE));
            totals.merge(key, gap, BigDecimal::add);
            members.computeIfAbsent(key, k -> new ArrayList<>()).add(a);
        }
        for (Map.Entry<AccrualKey, BigDecimal> e : totals.entrySet()) {
            AccrualKey k = e.getKey();
            SavingsAccount any = members.get(k).get(0);
            book.post(any, "SAVINGS_ACCRUAL:" + date + ":" + k.branchId() + ":" + k.expenseCode() + ":" + k.payableCode(),
                    "SAVINGS_INTEREST_ACCRUED", "Savings interest accrued " + date, date, List.of(
                            new PostingService.Line(k.expenseCode(), k.branchId(), e.getValue(), null, null, null, null),
                            new PostingService.Line(k.payableCode(), k.branchId(), null, e.getValue(), null, null, null)), actorId);
            for (SavingsAccount a : members.get(k)) {
                a.setAccruedInLedger(a.getAccruedInLedger().add(interest.ledgerGap(a)));
                accountRepository.save(a);
            }
        }
    }
}
