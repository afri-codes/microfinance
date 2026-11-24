package tz.com.microfinace.savings.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.savings.entities.SavingsAccount;
import tz.com.microfinace.savings.entities.SavingsAccountStatus;
import tz.com.microfinace.savings.entities.TransactionStatus;
import tz.com.microfinace.savings.repositories.SavingsAccountRepository;
import tz.com.microfinace.savings.repositories.SavingsTransactionRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class SavingsDirectoryImpl implements SavingsDirectory {
    private final SavingsAccountRepository accountRepository;
    private final SavingsTransactionRepository transactionRepository;
    private final ProductCatalog productCatalog;
    private final SavingsEndOfDay endOfDay;
    private final SavingsBook book;
    private final tz.com.microfinace.savings.repositories.SavingsHoldRepository holdRepository;
    private final tz.com.microfinace.accounting.services.GlAccountDirectory glAccountDirectory;

    @Override
    @Transactional(readOnly = true)
    public BigDecimal totalBalance(UUID tenantId, UUID customerId, String currency) {
        return accountRepository.findOpenByCustomer(tenantId, customerId).stream().filter(a -> a.getCurrency().equals(currency))
                .map(SavingsAccount::getLedgerBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        return byAccount(tenantId, GlRole.SAVINGS_CONTROL, SavingsAccount::getLedgerBalance);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> interestPayableByLedgerAccount(UUID tenantId) {
        return byAccount(tenantId, GlRole.INTEREST_PAYABLE, SavingsAccount::getAccruedInLedger);
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> openItems(UUID tenantId) {
        List<String> items = new ArrayList<>();
        for (SavingsAccount a : accountRepository.findByTenantIdAndStatusInOrderByAccountNo(tenantId, EnumSet.allOf(SavingsAccountStatus.class))) {
            transactionRepository.findByAccountIdAndStatus(a.getId(), TransactionStatus.PENDING_APPROVAL)
                    .forEach(t -> items.add("withdrawal " + t.getTransactionNo() + " from " + a.getAccountNo() + " waits for approval"));
        }
        return items;
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> tenantsWithOpenAccounts() {
        return accountRepository.findTenantsWithOpenAccounts();
    }

    @Override
    public List<String> runEndOfDay(UUID tenantId, LocalDate date, UUID actorId) {
        return endOfDay.run(tenantId, date, actorId).getErrors();
    }

    private Map<String, BigDecimal> byAccount(UUID tenantId, GlRole role, java.util.function.Function<SavingsAccount, BigDecimal> amount) {
        Map<UUID, VersionResponse> versions = new HashMap<>();
        Map<String, BigDecimal> out = new TreeMap<>();
        for (SavingsAccount a : accountRepository.findByTenantIdAndStatusInOrderByAccountNo(tenantId, EnumSet.allOf(SavingsAccountStatus.class))) {
            VersionResponse v = versions.computeIfAbsent(a.getProductVersionId(), id -> productCatalog.getVersion(tenantId, id));
            String code = v.getGlMappings().get(role);
            if (code != null) out.merge(code + "|" + a.getCurrency(), amount.apply(a), BigDecimal::add); // per currency (BP-53)
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AccountBalance> balance(UUID tenantId, UUID accountId) {
        return accountRepository.findByIdAndTenantId(accountId, tenantId).map(a -> new AccountBalance(a.getLedgerBalance(), a.getCurrency()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SweepSource> sweepSource(UUID tenantId, UUID accountId) {
        return accountRepository.findByIdAndTenantId(accountId, tenantId).filter(a -> Boolean.TRUE.equals(a.getAutoSweep()) && a.getStatus() == SavingsAccountStatus.ACTIVE)
                .map(a -> new SweepSource(a.getId(), a.getAccountNo(), a.getCustomerId(), a.getCurrency(),
                        book.available(a, productCatalog.getVersion(tenantId, a.getProductVersionId()), java.time.LocalDate.now(), null).max(BigDecimal.ZERO)));
    }

    @Override
    @Transactional
    public UUID adjust(UUID tenantId, Adjustment a, UUID actorId) {
        var seen = transactionRepository.findByTenantIdAndIdempotencyKey(tenantId, a.reference());
        if (seen.isPresent()) return seen.get().getId();
        SavingsAccount account = accountRepository.findByIdAndTenantId(a.accountId(), tenantId)
                .orElseThrow(() -> new afriUtils.responses.AfriException("Savings account not found", afriUtils.enums.ResponseEnum.NOT_FOUND));
        if (!account.isOpen()) throw new afriUtils.responses.AfriException(account.getAccountNo() + " is closed", afriUtils.enums.ResponseEnum.VALIDATION_ERROR);
        if (a.amount() == null || a.amount().signum() <= 0) throw new afriUtils.responses.AfriException("The amount is positive", afriUtils.enums.ResponseEnum.VALIDATION_ERROR);
        VersionResponse v = productCatalog.getVersion(tenantId, account.getProductVersionId());
        LocalDate today = LocalDate.now();
        if (!a.credit() && a.amount().compareTo(book.available(account, v, today, null)) > 0) {
            throw new afriUtils.responses.AfriException("Only " + book.available(account, v, today, null).max(BigDecimal.ZERO).toPlainString() + " is available on " + account.getAccountNo(),
                    afriUtils.enums.ResponseEnum.VALIDATION_ERROR);
        }
        String savings = book.gl(v, GlRole.SAVINGS_CONTROL);
        List<tz.com.microfinace.accounting.services.PostingService.Line> journal = a.credit()
                ? List.of(book.debit(account, a.counterAccountCode(), a.amount()), book.credit(account, savings, a.amount()))
                : List.of(book.debit(account, savings, a.amount()), book.credit(account, a.counterAccountCode(), a.amount()));
        List<tz.com.microfinace.savings.entities.SavingsTransaction> written = book.apply(account, new SavingsBook.Event(a.eventType(), a.narration() + " -",
                tz.com.microfinace.savings.entities.Channel.SYSTEM, today, a.reference(), a.reference(), null, actorId),
                List.of(new SavingsBook.Leg(a.type(), a.credit() ? tz.com.microfinace.savings.entities.Direction.CREDIT : tz.com.microfinace.savings.entities.Direction.DEBIT,
                        a.amount(), a.narration())), journal);
        accountRepository.save(account);
        return written.get(0).getId();
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal available(UUID tenantId, UUID accountId) {
        SavingsAccount account = accountRepository.findByIdAndTenantId(accountId, tenantId)
                .orElseThrow(() -> new afriUtils.responses.AfriException("Savings account not found", afriUtils.enums.ResponseEnum.NOT_FOUND));
        return book.available(account, productCatalog.getVersion(tenantId, account.getProductVersionId()), LocalDate.now(), null).max(BigDecimal.ZERO);
    }

    @Override
    @Transactional
    public void setAutoSweep(UUID tenantId, UUID accountId, boolean on, UUID actorId) {
        SavingsAccount a = accountRepository.findByIdAndTenantId(accountId, tenantId)
                .orElseThrow(() -> new afriUtils.responses.AfriException("Savings account not found", afriUtils.enums.ResponseEnum.NOT_FOUND));
        if (!a.isOpen()) throw new afriUtils.responses.AfriException(a.getAccountNo() + " is closed", afriUtils.enums.ResponseEnum.VALIDATION_ERROR);
        a.setAutoSweep(on);
        a.setUpdatedBy(actorId);
        accountRepository.save(a);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> accountIdByNumber(UUID tenantId, String accountNo) {
        return accountRepository.findByTenantIdAndAccountNo(tenantId, accountNo.trim().toUpperCase(Locale.ROOT)).map(SavingsAccount::getId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccountSummary> openAccountsOfCustomers(UUID tenantId, java.util.Set<UUID> customerIds) {
        return accountRepository.findByTenantIdAndStatusInOrderByAccountNo(tenantId, java.util.EnumSet.complementOf(java.util.EnumSet.of(
                tz.com.microfinace.savings.entities.SavingsAccountStatus.CLOSED))).stream().filter(a -> customerIds.contains(a.getCustomerId()))
                .map(a -> new AccountSummary(a.getId(), a.getAccountNo(), a.getCustomerId(), a.getCurrency(), a.getLedgerBalance())).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> openAccountsOf(UUID tenantId, UUID customerId) {
        return accountRepository.findOpenByCustomer(tenantId, customerId).stream().map(SavingsAccount::getId).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public UUID customerOf(UUID tenantId, UUID accountId) {
        return accountRepository.findByIdAndTenantId(accountId, tenantId).map(SavingsAccount::getCustomerId).orElseThrow();
    }

    @Override
    @Transactional
    public UUID offsetForLoan(UUID tenantId, UUID accountId, BigDecimal amount, String loanNo, String reference, UUID actorId) {
        SavingsAccount account = accountRepository.findById(accountId).filter(a -> a.getTenantId().equals(tenantId))
                .orElseThrow(() -> new afriUtils.responses.AfriException("Savings account not found", afriUtils.enums.ResponseEnum.NOT_FOUND));
        if (!account.isOpen()) throw new afriUtils.responses.AfriException(account.getAccountNo() + " is closed", afriUtils.enums.ResponseEnum.VALIDATION_ERROR);
        java.time.LocalDate today = java.time.LocalDate.now();
        List<tz.com.microfinace.savings.entities.SavingsHold> holds = holdRepository.findByAccountIdAndStatus(accountId, tz.com.microfinace.savings.entities.HoldStatus.ACTIVE)
                .stream().filter(h -> h.isEffective(today)).toList();
        if (holds.stream().anyMatch(h -> h.getType() == tz.com.microfinace.savings.entities.HoldType.FREEZE)) {
            throw new afriUtils.responses.AfriException(account.getAccountNo() + " is frozen", afriUtils.enums.ResponseEnum.VALIDATION_ERROR);
        }
        // the loan's own lien does not stand in the way; other holds do
        BigDecimal otherHolds = holds.stream().filter(h -> !(h.getType() == tz.com.microfinace.savings.entities.HoldType.LIEN && loanNo.equals(h.getReferenceId())))
                .map(h -> h.getAmount() == null ? BigDecimal.ZERO : h.getAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (amount.compareTo(account.getLedgerBalance().subtract(otherHolds)) > 0) {
            throw new afriUtils.responses.AfriException("Only " + account.getLedgerBalance().subtract(otherHolds).max(BigDecimal.ZERO).toPlainString()
                    + " can be offset from " + account.getAccountNo(), afriUtils.enums.ResponseEnum.VALIDATION_ERROR);
        }
        tz.com.microfinace.product.dto.VersionResponse v = productCatalog.getVersion(tenantId, account.getProductVersionId());
        glAccountDirectory.ensureDefaultAccount(tenantId, tz.com.microfinace.loans.services.LoanBook.OFFSET_CLEARING, actorId); // charts from before E-28
        List<tz.com.microfinace.accounting.services.PostingService.Line> journal = List.of(
                book.debit(account, book.gl(v, GlRole.SAVINGS_CONTROL), amount), book.credit(account, tz.com.microfinace.loans.services.LoanBook.OFFSET_CLEARING, amount));
        List<tz.com.microfinace.savings.entities.SavingsTransaction> written = book.apply(account, new SavingsBook.Event("SAVINGS_LOAN_OFFSET", "Offset to loan " + loanNo + " from",
                tz.com.microfinace.savings.entities.Channel.SYSTEM, today, reference, reference, null, actorId),
                List.of(new SavingsBook.Leg(tz.com.microfinace.savings.entities.TransactionType.LOAN_OFFSET, tz.com.microfinace.savings.entities.Direction.DEBIT,
                        amount, "Offset to overdue loan " + loanNo)), journal);
        BigDecimal left = amount;
        for (tz.com.microfinace.savings.entities.SavingsHold h : holds) {
            if (left.signum() <= 0 || h.getType() != tz.com.microfinace.savings.entities.HoldType.LIEN || !loanNo.equals(h.getReferenceId()) || h.getAmount() == null) continue;
            BigDecimal take = left.min(h.getAmount());
            h.setAmount(h.getAmount().subtract(take));
            if (h.getAmount().signum() == 0) {
                h.setStatus(tz.com.microfinace.savings.entities.HoldStatus.RELEASED);
                h.setReleasedBy(actorId);
                h.setReleasedAt(java.time.LocalDateTime.now());
                h.setReleaseReason("Used to pay loan " + loanNo);
            }
            holdRepository.save(h);
            left = left.subtract(take);
        }
        accountRepository.save(account);
        return written.get(0).getId();
    }
}
