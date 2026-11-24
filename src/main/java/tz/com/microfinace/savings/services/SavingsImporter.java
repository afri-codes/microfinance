package tz.com.microfinace.savings.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.entities.ProductCategory;
import tz.com.microfinace.product.entities.ProductFamily;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.savings.entities.*;
import tz.com.microfinace.savings.repositories.SavingsAccountRepository;
import tz.com.microfinace.savings.repositories.SavingsTransactionRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Data migration (E-19): opens an existing savings account with the balance brought over from the legacy system at
 * cut-over. The account starts where the legacy one stopped: interest accrues from the day after cut-over, this
 * month's maintenance fee and the opening fee are not charged again. The journal is the caller's: the account's
 * ledger lines are returned so the migration posts one opening journal for the whole batch.
 */
@Component
@RequiredArgsConstructor
public class SavingsImporter {
    private static final Set<ProductCategory> TERM = EnumSet.of(ProductCategory.FIXED_DEPOSIT, ProductCategory.LOCKED_SAVINGS);

    private final SavingsAccountRepository accountRepository;
    private final SavingsTransactionRepository transactionRepository;
    private final CustomerService customerService;
    private final OrgUnitDirectory orgUnitDirectory;
    private final ProductCatalog productCatalog;
    private final SavingsBook book;

    /**
     * @param branchId        null = the customer's branch
     * @param accruedInterest interest earned but not yet credited, carried as interest payable
     * @param dormant         dormant in the legacy system; the account keeps that status until reactivated
     */
    public record Import(UUID tenantId, UUID customerId, UUID productId, UUID branchId, LocalDate cutOverDate, BigDecimal balance,
                         BigDecimal accruedInterest, LocalDate openedOn, Integer termMonths, LocalDate maturityDate, boolean dormant,
                         LocalDate lastActivityOn, String legacyRef, UUID actorId) {
    }

    public record Imported(UUID accountId, String accountNo, String currency, List<PostingService.Line> ledgerLines) {
    }

    @Transactional
    public Imported importAccount(Import in) {
        CustomerProductView customer = customerService.getForProducts(in.tenantId(), in.customerId());
        if (!customer.isActive()) {
            throw new AfriException(customer.displayName() + " is " + customer.status(), ResponseEnum.VALIDATION_ERROR);
        }
        UUID branchId = in.branchId() != null ? in.branchId() : customer.branchId();
        if (branchId == null) throw new AfriException("Give the branch of the account", ResponseEnum.VALIDATION_ERROR);
        orgUnitDirectory.requireOperatingUnit(in.tenantId(), branchId);
        // The terms in force when the account starts running on the platform: the day after cut-over, or today when the
        // products were set up after the cut-over date (a pilot configures its products while preparing the migration)
        LocalDate onPlatform = in.cutOverDate().plusDays(1).isAfter(LocalDate.now()) ? in.cutOverDate().plusDays(1) : LocalDate.now();
        VersionResponse v = productCatalog.requireSellable(in.tenantId(), in.productId(), branchId, onPlatform);
        if (v.getFamily() != ProductFamily.SAVINGS) {
            throw new AfriException(v.getProductName() + " is not a savings product", ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal balance = nonNegative(in.balance(), "balance");
        BigDecimal accrued = nonNegative(in.accruedInterest() == null ? BigDecimal.ZERO : in.accruedInterest(), "accrued interest");
        if (in.openedOn() == null || in.openedOn().isAfter(in.cutOverDate())) {
            throw new AfriException("The opening date must be on or before the cut-over date", ResponseEnum.VALIDATION_ERROR);
        }
        boolean term = TERM.contains(v.getCategory());
        if (v.getCategory() != ProductCategory.FIXED_DEPOSIT
                && accountRepository.existsByTenantIdAndCustomerIdAndProductIdAndStatusNot(in.tenantId(), customer.id(), v.getProductId(), SavingsAccountStatus.CLOSED)) {
            throw new AfriException(customer.displayName() + " already has an open " + v.getProductName() + " account", ResponseEnum.VALIDATION_ERROR);
        }
        LocalDate maturity = null;
        if (term) {
            if (in.termMonths() == null || in.termMonths() <= 0) throw new AfriException("Give the term in months", ResponseEnum.VALIDATION_ERROR);
            maturity = in.maturityDate() != null ? in.maturityDate() : in.openedOn().plusMonths(in.termMonths());
            if (!maturity.isAfter(in.cutOverDate())) {
                throw new AfriException("The deposit matured on " + maturity + "; migrate it as released or renewed", ResponseEnum.VALIDATION_ERROR);
            }
            if (balance.signum() == 0) throw new AfriException("A term deposit cannot be empty", ResponseEnum.VALIDATION_ERROR);
        } else if (in.termMonths() != null || in.maturityDate() != null) {
            throw new AfriException("Terms and maturity dates apply to fixed deposits and locked savings only", ResponseEnum.VALIDATION_ERROR);
        }

        SavingsAccount a = new SavingsAccount();
        a.setTenantId(in.tenantId());
        a.setAccountNo(DocumentNumbers.next("SA", no -> accountRepository.existsByTenantIdAndAccountNo(in.tenantId(), no)));
        a.setCustomerId(customer.id());
        a.setProductId(v.getProductId());
        a.setProductVersionId(v.getId());
        a.setBranchId(branchId);
        a.setCurrency(v.getCurrency());
        a.setMandate(customer.type() == CustomerType.JOINT ? Mandate.ANY_ONE : Mandate.SINGLE);
        a.setOpenedOn(in.openedOn());
        a.setTermMonths(term ? in.termMonths() : null);
        a.setMaturityDate(maturity);
        a.setMaturityInstruction(term ? MaturityInstruction.RELEASE : null);
        a.setStatus(in.dormant() ? SavingsAccountStatus.DORMANT : SavingsAccountStatus.ACTIVE);
        a.setDormantSince(in.dormant() ? in.cutOverDate() : null);
        a.setLedgerBalance(balance);
        a.setAccruedInterest(accrued);
        a.setAccruedInLedger(accrued);
        a.setOpeningFeeCharged(true);
        a.setLastAccrualDate(in.cutOverDate());
        a.setLastMaintenanceFeeMonth(YearMonth.from(in.cutOverDate()).toString());
        a.setLastCustomerActivityOn(in.lastActivityOn() != null ? in.lastActivityOn() : in.cutOverDate());
        a.setCreatedBy(in.actorId());
        a = accountRepository.save(a);

        if (balance.signum() > 0) {
            SavingsTransaction t = new SavingsTransaction();
            t.setTenantId(in.tenantId());
            t.setAccountId(a.getId());
            t.setTransactionNo(DocumentNumbers.next("ST", no -> transactionRepository.existsByTenantIdAndTransactionNo(in.tenantId(), no)));
            t.setType(TransactionType.MIGRATED_BALANCE);
            t.setDirection(Direction.CREDIT);
            t.setAmount(balance);
            t.setChannel(Channel.SYSTEM);
            t.setBusinessDate(in.cutOverDate());
            t.setExternalRef(in.legacyRef());
            t.setIdempotencyKey("MIGRATED:" + a.getId());
            t.setStatus(TransactionStatus.POSTED);
            t.setBalanceAfter(balance);
            t.setNarration("Balance brought forward from legacy account " + in.legacyRef());
            t.setCreatedBy(in.actorId());
            transactionRepository.save(t);
        }
        // Cr savings control and interest payable; the migration offsets them against its clearing account
        List<PostingService.Line> lines = List.of(book.credit(a, book.gl(v, GlRole.SAVINGS_CONTROL), balance),
                book.credit(a, book.gl(v, GlRole.INTEREST_PAYABLE), accrued));
        return new Imported(a.getId(), a.getAccountNo(), a.getCurrency(), lines);
    }

    private static BigDecimal nonNegative(BigDecimal v, String what) {
        if (v == null || v.signum() < 0) throw new AfriException("The " + what + " must be zero or more", ResponseEnum.VALIDATION_ERROR);
        return v;
    }
}
