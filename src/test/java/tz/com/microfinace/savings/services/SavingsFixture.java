package tz.com.microfinace.savings.services;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.entities.CustomerSegment;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.kyc.services.KycService;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.*;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.savings.entities.*;
import tz.com.microfinace.savings.repositories.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** In-memory savings repositories behind the real services; the ledger and product catalog are mocks. */
class SavingsFixture {
    final UUID tenantId = UUID.randomUUID();
    final UUID branch = UUID.randomUUID();
    final UUID customerId = UUID.randomUUID();
    final AuthContext teller = new AuthContext(UUID.randomUUID(), tenantId, branch, "ADMIN");
    final AuthContext manager = new AuthContext(UUID.randomUUID(), tenantId, branch, "ADMIN");

    final Map<UUID, SavingsAccount> accounts = new LinkedHashMap<>();
    final Map<UUID, SavingsTransaction> transactions = new LinkedHashMap<>();
    final Map<UUID, SavingsHold> holds = new LinkedHashMap<>();
    final Map<UUID, VersionResponse> versions = new HashMap<>();
    final List<PostingService.Posting> postings = new ArrayList<>();
    CustomerProductView customer = customer(CustomerStatus.ACTIVE, CustomerSegment.BUSINESS_OWNER);
    SavingsSettings settings;

    final SavingsAccountRepository accountRepository = mock(SavingsAccountRepository.class);
    final SavingsTransactionRepository transactionRepository = mock(SavingsTransactionRepository.class);
    final SavingsHoldRepository holdRepository = mock(SavingsHoldRepository.class);
    final SavingsSettingsRepository settingsRepository = mock(SavingsSettingsRepository.class);
    final SavingsInterestAccrualRepository accrualRepository = mock(SavingsInterestAccrualRepository.class);
    final PostingService postingService = mock(PostingService.class);
    final ProductCatalog productCatalog = mock(ProductCatalog.class);
    final CustomerService customerService = mock(CustomerService.class);
    final KycService kycService = mock(KycService.class);
    final OrgUnitDirectory orgUnitDirectory = mock(OrgUnitDirectory.class);
    final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
    final tz.com.microfinace.cash.services.TellerCash tellerCash = mock(tz.com.microfinace.cash.services.TellerCash.class);

    final SavingsBook book = new SavingsBook(accountRepository, transactionRepository, holdRepository, settingsRepository, postingService);
    final SavingsInterest interest = new SavingsInterest(accrualRepository, transactionRepository, book);
    final tz.com.microfinace.fxReference.services.FxRates fxRates = mock(tz.com.microfinace.fxReference.services.FxRates.class);
    final tz.com.microfinace.accounting.services.FxBalancer fxBalancer = mock(tz.com.microfinace.accounting.services.FxBalancer.class);
    /** AML monitoring allows everything unless a test says otherwise. */
    final tz.com.microfinace.compliance.services.TransactionMonitor monitor = org.mockito.Mockito.mock(tz.com.microfinace.compliance.services.TransactionMonitor.class,
            inv -> inv.getMethod().getName().equals("check") ? new tz.com.microfinace.compliance.services.TransactionMonitor.Decision(
                    tz.com.microfinace.compliance.entities.AmlOutcome.ALLOW, null, 0, java.util.List.of()) : null);
    final SavingsServiceImpl service = new SavingsServiceImpl(accountRepository, transactionRepository, holdRepository, settingsRepository, book,
            interest, productCatalog, customerService, kycService, orgUnitDirectory, postingService, eventPublisher, tellerCash, fxRates, fxBalancer, monitor);
    final SavingsEndOfDay endOfDay = new SavingsEndOfDay(accountRepository, holdRepository, interest, book, productCatalog, eventPublisher,
            mock(PlatformTransactionManager.class));
    {
        org.springframework.test.util.ReflectionTestUtils.setField(endOfDay, "entityManager", mock(jakarta.persistence.EntityManager.class));
    }

    SavingsFixture() {
        when(customerService.getForProducts(eq(tenantId), any())).thenAnswer(inv -> customer);
        when(kycService.approvedTier(eq(tenantId), any())).thenReturn(Optional.of(KycTier.STANDARD));
        when(settingsRepository.findByTenantId(tenantId)).thenAnswer(inv -> Optional.ofNullable(settings));
        when(productCatalog.getVersion(eq(tenantId), any())).thenAnswer(inv -> versions.get(inv.getArgument(1)));
        when(productCatalog.requireSellable(eq(tenantId), any(), any(), any())).thenAnswer(inv -> versions.values().stream()
                .filter(v -> v.getProductId().equals(inv.getArgument(1))).findFirst().orElseThrow());
        when(postingService.post(any())).thenAnswer(inv -> {
            postings.add(inv.getArgument(0));
            JournalResponse j = new JournalResponse();
            j.setId(UUID.randomUUID());
            return j;
        });
        when(postingService.reverse(any(), any(), any(), any(), any(), any())).thenAnswer(inv -> {
            JournalResponse j = new JournalResponse();
            j.setId(UUID.randomUUID());
            return j;
        });

        when(accountRepository.save(any())).thenAnswer(inv -> store(accounts, inv.getArgument(0)));
        when(accountRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(accounts.get(inv.getArgument(0))));
        when(accountRepository.existsByTenantIdAndCustomerIdAndProductIdAndStatusNot(eq(tenantId), any(), any(), any())).thenAnswer(inv ->
                accounts.values().stream().anyMatch(a -> a.getCustomerId().equals(inv.getArgument(1)) && a.getProductId().equals(inv.getArgument(2))
                        && a.getStatus() != inv.getArgument(3)));
        when(accountRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(accounts.get(inv.getArgument(0))));
        when(accountRepository.findByTenantIdAndStatusInOrderByAccountNo(eq(tenantId), any())).thenAnswer(inv -> {
            Collection<SavingsAccountStatus> statuses = inv.getArgument(1);
            return accounts.values().stream().filter(a -> statuses.contains(a.getStatus())).toList();
        });

        when(transactionRepository.save(any())).thenAnswer(inv -> store(transactions, inv.getArgument(0)));
        when(transactionRepository.saveAndFlush(any())).thenAnswer(inv -> store(transactions, inv.getArgument(0)));
        when(transactionRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(transactions.get(inv.getArgument(0))));
        when(transactionRepository.findByTenantIdAndIdempotencyKey(eq(tenantId), any())).thenAnswer(inv -> transactions.values().stream()
                .filter(t -> inv.getArgument(1).equals(t.getIdempotencyKey())).findFirst());
        when(transactionRepository.findByParentId(any())).thenAnswer(inv -> transactions.values().stream()
                .filter(t -> inv.getArgument(0).equals(t.getParentId())).toList());
        when(transactionRepository.findByAccountIdAndStatus(any(), any())).thenAnswer(inv -> transactions.values().stream()
                .filter(t -> t.getAccountId().equals(inv.getArgument(0)) && t.getStatus() == inv.getArgument(1)).toList());
        when(transactionRepository.netAfter(any(), any())).thenAnswer(inv -> transactions.values().stream()
                .filter(t -> t.getAccountId().equals(inv.getArgument(0)) && t.getBusinessDate().isAfter(inv.getArgument(1))
                        && (t.getStatus() == TransactionStatus.POSTED || t.getStatus() == TransactionStatus.REVERSED))
                .map(SavingsTransaction::signedAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
        when(transactionRepository.count(any(), any(), any(), any())).thenAnswer(inv -> transactions.values().stream()
                .filter(t -> t.getAccountId().equals(inv.getArgument(0)) && t.getType() == inv.getArgument(1)
                        && (t.getStatus() == TransactionStatus.POSTED || t.getStatus() == TransactionStatus.PENDING_APPROVAL)).count());
        when(transactionRepository.sum(any(), any(), any(), any())).thenReturn(BigDecimal.ZERO);

        when(holdRepository.save(any())).thenAnswer(inv -> store(holds, inv.getArgument(0)));
        when(holdRepository.findByAccountIdAndStatus(any(), any())).thenAnswer(inv -> holds.values().stream()
                .filter(h -> h.getAccountId().equals(inv.getArgument(0)) && h.getStatus() == inv.getArgument(1)).toList());
        when(holdRepository.findByAccountIdOrderByCreatedAtDesc(any())).thenAnswer(inv -> holds.values().stream()
                .filter(h -> h.getAccountId().equals(inv.getArgument(0))).toList());
        when(holdRepository.findByIdAndAccountId(any(), any())).thenAnswer(inv -> Optional.ofNullable(holds.get(inv.getArgument(0))));
        when(holdRepository.findByTenantIdAndStatusAndExpiresOnBefore(any(), any(), any())).thenReturn(List.of());
    }

    /** A published savings product version with the default chart's accounts mapped. */
    VersionResponse product(ProductCategory category, SavingsTerms terms, ProductFee... fees) {
        VersionResponse v = new VersionResponse();
        v.setId(UUID.randomUUID());
        v.setProductId(UUID.randomUUID());
        v.setProductCode(category.name());
        v.setProductName(category.name().replace('_', ' '));
        v.setFamily(ProductFamily.SAVINGS);
        v.setCategory(category);
        v.setVersionNo(1);
        v.setCurrency("TZS");
        v.setSavingsTerms(terms);
        v.setFees(List.of(fees));
        v.setGlMappings(Map.of(GlRole.SAVINGS_CONTROL, "2110", GlRole.INTEREST_EXPENSE, "5100", GlRole.INTEREST_PAYABLE, "2200",
                GlRole.FEE_INCOME, "4200", GlRole.WITHHOLDING_TAX_PAYABLE, "2310", GlRole.TAX_PAYABLE, "2320"));
        versions.put(v.getId(), v);
        return v;
    }

    static SavingsTerms terms(String minOpening, String minBalance, String rate) {
        SavingsTerms t = new SavingsTerms();
        t.setMinOpeningBalance(minOpening == null ? null : new BigDecimal(minOpening));
        t.setMinBalance(minBalance == null ? null : new BigDecimal(minBalance));
        t.setInterestRate(new BigDecimal(rate));
        t.setInterestBalanceBasis(InterestBalanceBasis.DAILY_BALANCE);
        t.setInterestPostingFrequency(InterestPostingFrequency.MONTHLY);
        t.setWithholdingTaxRate(new BigDecimal("10"));
        t.setWithdrawalsAllowed(true);
        return t;
    }

    static ProductFee fee(FeeType type, FeeBasis basis, String value, String taxRate) {
        return new ProductFee(type.name(), type, basis, new BigDecimal(value), type == FeeType.MAINTENANCE ? FeeChargeTime.MONTHLY
                : type == FeeType.ACCOUNT_OPENING ? FeeChargeTime.UPFRONT : FeeChargeTime.ON_EVENT, taxRate == null ? null : new BigDecimal(taxRate), false);
    }

    CustomerProductView customer(CustomerStatus status, CustomerSegment segment) {
        return new CustomerProductView(customerId, tenantId, "CU-1", "Asha Juma", CustomerType.INDIVIDUAL, status, segment,
                LocalDate.now().minusYears(30), branch, null, Set.of());
    }

    /** Every journal sent to the ledger balances. */
    boolean allPostingsBalance() {
        return postings.stream().allMatch(p -> p.lines().stream().map(l -> Optional.ofNullable(l.debit()).orElse(BigDecimal.ZERO)
                .subtract(Optional.ofNullable(l.credit()).orElse(BigDecimal.ZERO))).reduce(BigDecimal.ZERO, BigDecimal::add).signum() == 0);
    }

    private static <T extends tz.com.microfinace.common.BaseEntity<UUID>> T store(Map<UUID, T> map, T entity) {
        if (entity.getId() == null) entity.setId(UUID.randomUUID());
        if (entity.getCreatedAt() == null) entity.setCreatedAt(java.time.LocalDateTime.now());
        map.put(entity.getId(), entity);
        return entity;
    }
}
