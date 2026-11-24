package tz.com.microfinace.loans.services;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.transaction.PlatformTransactionManager;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.DocumentManagement.entities.Upload;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.services.TellerCash;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.entities.CustomerSegment;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldOps.services.CommitteeDirectory;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.kyc.services.KycService;
import tz.com.microfinace.loans.dto.ApplicationRequest;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.*;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.*;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.savings.services.SavingsDirectory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** In-memory loan repositories behind the real services; other packages are mocks. */
class LoanFixture {
    final UUID tenantId = UUID.randomUUID();
    final UUID branch = UUID.randomUUID();
    final UUID customerId = UUID.randomUUID();
    final AuthContext officer = ctx(), analyst = ctx(), manager = ctx(), operations = ctx(), member1 = ctx(), member2 = ctx();

    final Map<UUID, LoanApplication> applications = new LinkedHashMap<>();
    final Map<UUID, Loan> loans = new LinkedHashMap<>();
    final Map<UUID, LoanInstalment> instalments = new LinkedHashMap<>();
    final Map<UUID, LoanTransaction> transactions = new LinkedHashMap<>();
    final Map<UUID, LoanAllocation> allocations = new LinkedHashMap<>();
    final List<PostingService.Posting> postings = new ArrayList<>();
    LoanSettings settings;
    BigDecimal savings = new BigDecimal("1000000");
    CustomerProductView customer = new CustomerProductView(customerId, tenantId, "CU-1", "Asha Juma", CustomerType.INDIVIDUAL, CustomerStatus.ACTIVE,
            CustomerSegment.BUSINESS_OWNER, LocalDate.now().minusYears(35), branch, null, Set.of());
    final VersionResponse product = product();

    final LoanApplicationRepository applicationRepository = mock(LoanApplicationRepository.class);
    final LoanRepository loanRepository = mock(LoanRepository.class);
    final LoanInstalmentRepository instalmentRepository = mock(LoanInstalmentRepository.class);
    final LoanTransactionRepository transactionRepository = mock(LoanTransactionRepository.class);
    final LoanAllocationRepository allocationRepository = mock(LoanAllocationRepository.class);
    final LoanSettingsRepository settingsRepository = mock(LoanSettingsRepository.class);
    final ProductCatalog productCatalog = mock(ProductCatalog.class);
    final CustomerService customerService = mock(CustomerService.class);
    final KycService kycService = mock(KycService.class);
    final SavingsDirectory savingsDirectory = mock(SavingsDirectory.class);
    final CommitteeDirectory committeeDirectory = mock(CommitteeDirectory.class);
    final FileService fileService = mock(FileService.class);
    final PostingService postingService = mock(PostingService.class);
    final TellerCash tellerCash = mock(TellerCash.class);
    final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);

    final LoanBook book = new LoanBook(settingsRepository, transactionRepository, postingService, tellerCash);
    final LoanQueries queries = new LoanQueries(instalmentRepository, transactionRepository, productCatalog);
    final LoanApplicationServiceImpl applications() {
        return new LoanApplicationServiceImpl(applicationRepository, loanRepository, instalmentRepository, transactionRepository, book, queries,
                productCatalog, customerService, kycService, savingsDirectory, committeeDirectory, mock(OrgUnitDirectory.class), fileService, eventPublisher, (tenant, application) -> true, monitor, debtBurden, scoring,
                loanService, glAccounts, rulesRepository);
    }
    /** AML monitoring allows everything unless a test says otherwise. */
    final tz.com.microfinace.compliance.services.TransactionMonitor monitor = org.mockito.Mockito.mock(tz.com.microfinace.compliance.services.TransactionMonitor.class,
            inv -> inv.getMethod().getName().equals("check") ? new tz.com.microfinace.compliance.services.TransactionMonitor.Decision(
                    tz.com.microfinace.compliance.entities.AmlOutcome.ALLOW, null, 0, java.util.List.of()) : null);
    final tz.com.microfinace.integration.services.BureauService bureauService = mock(tz.com.microfinace.integration.services.BureauService.class);
    final tz.com.microfinace.loans.repositories.DebtBurdenSettingsRepository debtSettingsRepository = mock(tz.com.microfinace.loans.repositories.DebtBurdenSettingsRepository.class);
    final tz.com.microfinace.loans.repositories.DebtCheckRepository debtCheckRepository = mock(tz.com.microfinace.loans.repositories.DebtCheckRepository.class);
    final List<DebtCheck> debtChecks = new ArrayList<>();
    final DebtBurden debtBurden = new DebtBurden(debtSettingsRepository, debtCheckRepository, loanRepository, instalmentRepository, bureauService);
    {
        when(bureauService.recent(any(), any(), anyInt())).thenReturn(Optional.empty());
        when(debtCheckRepository.save(any())).thenAnswer(inv -> { debtChecks.add(inv.getArgument(0)); return inv.getArgument(0); });
    }
    /** Scoring sends every application to a person unless a test says otherwise. */
    final ApplicationScoring scoring = mock(ApplicationScoring.class, inv -> inv.getMethod().getName().equals("assess")
            ? new ApplicationScoring.Outcome(UUID.randomUUID(), 600, "C", ApplicationScoring.Decision.REVIEW, "band C: manual review", List.of(), null) : null);
    final LoanApplicationServiceImpl applicationService;
    final Map<UUID, SettlementOffer> offers = new LinkedHashMap<>();
    final SettlementOfferRepository offerRepository = mock(SettlementOfferRepository.class);
    final tz.com.microfinace.accounting.services.GlAccountDirectory glAccounts = mock(tz.com.microfinace.accounting.services.GlAccountDirectory.class);
    final LendingRulesRepository rulesRepository = mock(LendingRulesRepository.class);
    LendingRules rules = new LendingRules();
    final LoanServiceImpl loanService = new LoanServiceImpl(loanRepository, instalmentRepository, transactionRepository, allocationRepository, book, queries,
            productCatalog, postingService, tellerCash, eventPublisher, monitor, offerRepository);
    final LoanEndOfDay endOfDay = new LoanEndOfDay(loanRepository, instalmentRepository, book, productCatalog, mock(PlatformTransactionManager.class));
    {
        org.springframework.test.util.ReflectionTestUtils.setField(endOfDay, "entityManager", mock(jakarta.persistence.EntityManager.class));
        endOfDay.wire(rulesRepository, eventPublisher);
    }

    LoanFixture() {
        applicationService = applications();
        when(settingsRepository.findByTenantId(tenantId)).thenAnswer(inv -> Optional.ofNullable(settings));
        when(customerService.getForProducts(eq(tenantId), any())).thenAnswer(inv -> customer);
        when(kycService.approvedTier(eq(tenantId), any())).thenReturn(Optional.of(KycTier.STANDARD));
        when(savingsDirectory.totalBalance(any(), any(), any())).thenAnswer(inv -> savings);
        when(fileService.getFileById(any(), any())).thenReturn(new Upload());
        when(productCatalog.requireSellable(eq(tenantId), any(), any(), any())).thenReturn(product);
        when(productCatalog.getVersion(eq(tenantId), any())).thenReturn(product);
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

        when(rulesRepository.findByTenantId(tenantId)).thenAnswer(inv -> Optional.ofNullable(rules));
        stub(offerRepository, offers);
        when(offerRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(offers.get(inv.getArgument(0))));
        when(offerRepository.findFirstByTenantIdAndLoanIdAndStatusOrderByCreatedAtDesc(eq(tenantId), any(), any())).thenAnswer(inv -> offers.values().stream()
                .filter(o -> o.getLoanId().equals(inv.getArgument(1)) && o.getStatus() == inv.getArgument(2)).reduce((x, y) -> y));
        when(applicationRepository.existsByTenantIdAndRefinancesLoanIdAndStatusIn(eq(tenantId), any(), any())).thenAnswer(inv -> applications.values().stream()
                .anyMatch(a -> inv.getArgument(1).equals(a.getRefinancesLoanId()) && ((Collection<?>) inv.getArgument(2)).contains(a.getStatus())));
        stub(applicationRepository, applications);
        when(applicationRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(applications.get(inv.getArgument(0))));
        when(applicationRepository.findByTenantIdAndCustomerIdAndProductIdAndStatusIn(eq(tenantId), any(), any(), any())).thenAnswer(inv -> {
            Collection<ApplicationStatus> statuses = inv.getArgument(3);
            return applications.values().stream().filter(a -> a.getCustomerId().equals(inv.getArgument(1)) && statuses.contains(a.getStatus())).toList();
        });
        stub(loanRepository, loans);
        when(loanRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(loans.get(inv.getArgument(0))));
        when(loanRepository.countByTenantIdAndCustomerId(eq(tenantId), any())).thenAnswer(inv -> loans.values().stream()
                .filter(l -> l.getCustomerId().equals(inv.getArgument(1))).count());
        when(loanRepository.findByTenantIdAndCustomerIdAndStatus(eq(tenantId), any(), any())).thenAnswer(inv -> loans.values().stream()
                .filter(l -> l.getCustomerId().equals(inv.getArgument(1)) && l.getStatus() == inv.getArgument(2)).toList());
        when(loanRepository.findByTenantIdAndStatus(eq(tenantId), any())).thenAnswer(inv -> loans.values().stream()
                .filter(l -> l.getStatus() == inv.getArgument(1)).toList());
        stub(instalmentRepository, instalments);
        when(instalmentRepository.saveAll(any())).thenAnswer(inv -> {
            for (LoanInstalment i : (Iterable<LoanInstalment>) inv.getArgument(0)) instalmentRepository.save(i);
            return inv.getArgument(0);
        });
        doAnswer(inv -> {
            for (LoanInstalment i : (Iterable<LoanInstalment>) inv.getArgument(0)) instalments.remove(i.getId());
            return null;
        }).when(instalmentRepository).deleteAll(any());
        when(instalmentRepository.findByLoanIdOrderByNumber(any())).thenAnswer(inv -> instalments.values().stream()
                .filter(i -> i.getLoanId().equals(inv.getArgument(0))).sorted(Comparator.comparingInt(LoanInstalment::getNumber)).toList());
        stub(transactionRepository, transactions);
        when(transactionRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(transactions.get(inv.getArgument(0))));
        when(transactionRepository.findByTenantIdAndIdempotencyKey(eq(tenantId), any())).thenAnswer(inv -> transactions.values().stream()
                .filter(t -> inv.getArgument(1).equals(t.getIdempotencyKey())).findFirst());
        when(transactionRepository.findByLoanIdOrderByCreatedAt(any())).thenAnswer(inv -> transactions.values().stream()
                .filter(t -> t.getLoanId().equals(inv.getArgument(0))).toList());
        stub(allocationRepository, allocations);
        when(allocationRepository.findByTransactionId(any())).thenAnswer(inv -> allocations.values().stream()
                .filter(a -> a.getTransactionId().equals(inv.getArgument(0))).toList());
    }

    /** A declining-balance monthly loan product mapped to the default chart. */
    private VersionResponse product() {
        VersionResponse v = new VersionResponse();
        v.setId(UUID.randomUUID());
        v.setProductId(UUID.randomUUID());
        v.setProductCode("BIZ");
        v.setProductName("Biashara Loan");
        v.setFamily(ProductFamily.LOAN);
        v.setCategory(ProductCategory.INDIVIDUAL_BUSINESS);
        v.setCurrency("TZS");
        v.setLoanTerms(new LoanTerms(new BigDecimal("100000"), new BigDecimal("5000000"), 3, 24, InterestMethod.DECLINING_EQUAL_INSTALMENT,
                new BigDecimal("18"), new BigDecimal("30"), new BigDecimal("24"), 365, 0, 0, 1, false));
        v.setRepaymentFrequencies(Set.of(RepaymentFrequency.MONTHLY));
        v.setAllocationOrder(List.of(AllocationComponent.PENALTIES, AllocationComponent.FEES, AllocationComponent.INTEREST, AllocationComponent.PRINCIPAL));
        v.setFees(List.of(
                new ProductFee("PROC", FeeType.PROCESSING, FeeBasis.PERCENT, new BigDecimal("2"), FeeChargeTime.DEDUCTED_AT_DISBURSEMENT, new BigDecimal("18"), false),
                new ProductFee("ES", FeeType.EARLY_SETTLEMENT, FeeBasis.PERCENT, new BigDecimal("1"), FeeChargeTime.ON_EVENT, null, false)));
        v.setPenalties(List.of(new ProductPenalty(1, PenaltyBasis.PERCENT_OF_OVERDUE, new BigDecimal("5"), PenaltyFrequency.ONCE, null, 0)));
        v.setMinSavingsRatioPercent(new BigDecimal("10"));
        v.setRequiredDocuments(Set.of(DocumentType.NATIONAL_ID_OR_PASSPORT));
        Map<GlRole, String> gl = new EnumMap<>(GlRole.class);
        gl.putAll(Map.of(GlRole.LOAN_PORTFOLIO, "1210", GlRole.INTEREST_RECEIVABLE, "1220", GlRole.INTEREST_INCOME, "4100", GlRole.FEE_INCOME, "4200",
                GlRole.PENALTY_INCOME, "4300", GlRole.INTEREST_SUSPENSE, "2420", GlRole.LOAN_LOSS_PROVISION, "1290", GlRole.WRITE_OFF_EXPENSE, "5300",
                GlRole.TAX_PAYABLE, "2320"));
        v.setGlMappings(gl);
        return v;
    }

    /** A complete application: income, an accepted guarantor and the ID document. */
    ApplicationRequest request(String amount, int tenure) {
        return new ApplicationRequest(customerId, product.getProductId(), branch, new BigDecimal(amount), tenure, RepaymentFrequency.MONTHLY, null,
                "Stock for the shop", new BigDecimal("1500000"), new BigDecimal("600000"), BigDecimal.ZERO,
                List.of(new Guarantor(null, "Said Ali", "+255754000999", "19800101-11111-00001-11", "Brother", new BigDecimal("500000"), true)),
                List.of(), List.of(new ApplicationDocument(DocumentType.NATIONAL_ID_OR_PASSPORT, UUID.randomUUID())));
    }

    /** Takes an application all the way to a disbursed loan. */
    Loan disbursed(String amount, int tenure) {
        UUID id = applicationService.create(request(amount, tenure), officer).getId();
        applicationService.submit(id, officer);
        applicationService.recommend(id, new tz.com.microfinace.loans.dto.RecommendationRequest(true, "Good cash flow"), analyst);
        applicationService.approve(id, null, manager);
        applicationService.accept(id, officer);
        applicationService.requestDisbursement(id, new tz.com.microfinace.loans.dto.DisbursementRequest(Channel.BANK, "TRF-1"), operations);
        return loans.get(applicationService.authoriseDisbursement(id, manager).getId());
    }

    /** Moves the loan's dates back as if it had been disbursed that many months ago. */
    void ageLoan(Loan loan, int months) {
        loan.setDisbursedOn(loan.getDisbursedOn().minusMonths(months));
        loan.setLastProcessedDate(loan.getDisbursedOn());
        instalments.values().stream().filter(i -> i.getLoanId().equals(loan.getId())).forEach(i -> i.setDueDate(i.getDueDate().minusMonths(months)));
    }

    List<LoanInstalment> schedule(Loan loan) {
        return instalments.values().stream().filter(i -> i.getLoanId().equals(loan.getId())).sorted(Comparator.comparingInt(LoanInstalment::getNumber)).toList();
    }

    boolean balanced() {
        return postings.stream().allMatch(p -> p.lines().stream().map(l -> Optional.ofNullable(l.debit()).orElse(BigDecimal.ZERO)
                .subtract(Optional.ofNullable(l.credit()).orElse(BigDecimal.ZERO))).reduce(BigDecimal.ZERO, BigDecimal::add).signum() == 0);
    }

    private AuthContext ctx() {
        return new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    }

    private static <T extends BaseEntity<UUID>> void stub(org.springframework.data.jpa.repository.JpaRepository<T, UUID> repo, Map<UUID, T> map) {
        when(repo.save(any())).thenAnswer(inv -> {
            T e = inv.getArgument(0);
            if (e.getId() == null) e.setId(UUID.randomUUID());
            if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now().plusNanos(map.size() * 1000L));
            map.put(e.getId(), e);
            return e;
        });
        when(repo.findById(any())).thenAnswer(inv -> Optional.ofNullable(map.get(inv.getArgument(0))));
    }
}
