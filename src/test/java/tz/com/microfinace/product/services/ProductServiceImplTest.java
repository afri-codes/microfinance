package tz.com.microfinace.product.services;

import afriUtils.responses.AfriException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.product.dto.*;
import tz.com.microfinace.product.entities.*;
import tz.com.microfinace.product.repositories.ProductChangeRepository;
import tz.com.microfinace.product.repositories.ProductPolicyRepository;
import tz.com.microfinace.product.repositories.ProductRepository;
import tz.com.microfinace.product.repositories.ProductVersionRepository;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProductServiceImplTest {
    @Mock ProductRepository productRepository;
    @Mock ProductVersionRepository versionRepository;
    @Mock ProductPolicyRepository policyRepository;
    @Mock ProductChangeRepository changeRepository;
    @Mock TenantService tenantService;
    @Mock OrgUnitDirectory orgUnitDirectory;
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock tz.com.microfinace.accounting.services.GlAccountDirectory glAccountDirectory;
    ProductServiceImpl service;

    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext maker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final AuthContext checker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, Product> products = new HashMap<>();
    private final List<ProductVersion> versions = new ArrayList<>();
    private final List<ProductChange> changes = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new ProductServiceImpl(productRepository, versionRepository, policyRepository, changeRepository, tenantService,
                orgUnitDirectory, eventPublisher, JsonMapper.builder().build(), glAccountDirectory);
        when(tenantService.getSettings(tenantId)).thenReturn(new TenantSettingsDto("TZS", null, null, null, null));
        when(productRepository.save(any())).thenAnswer(inv -> {
            Product p = inv.getArgument(0);
            if (p.getId() == null) p.setId(UUID.randomUUID());
            products.put(p.getId(), p);
            return p;
        });
        when(productRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(products.get(inv.getArgument(0))));
        when(versionRepository.save(any())).thenAnswer(inv -> {
            ProductVersion v = inv.getArgument(0);
            if (v.getId() == null) {
                v.setId(UUID.randomUUID());
                versions.add(v);
            }
            return v;
        });
        when(versionRepository.findByProductIdAndVersionNo(any(), anyInt())).thenAnswer(inv -> versions.stream()
                .filter(v -> v.getProductId().equals(inv.getArgument(0)) && v.getVersionNo() == (int) inv.getArgument(1)).findFirst());
        when(versionRepository.findByProductIdOrderByVersionNoDesc(any())).thenAnswer(inv -> versions.stream()
                .filter(v -> v.getProductId().equals(inv.getArgument(0)))
                .sorted(Comparator.comparingInt(ProductVersion::getVersionNo).reversed()).toList());
        when(versionRepository.findByProductIdAndStatusIn(any(), any())).thenAnswer(inv -> {
            Collection<VersionStatus> statuses = inv.getArgument(1);
            return versions.stream().filter(v -> v.getProductId().equals(inv.getArgument(0)) && statuses.contains(v.getStatus())).toList();
        });
        when(changeRepository.save(any())).thenAnswer(inv -> {
            changes.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
        when(policyRepository.findByTenantId(tenantId)).thenReturn(Optional.empty());
    }

    @Test
    void createsALoanProductWithADraftVersionAndDefaults() {
        ProductResponse created = service.createProduct(new ProductRequest("biz-01", "Biashara Loan", null, ProductCategory.INDIVIDUAL_BUSINESS, loanTerms()), maker);

        assertThat(created.getCode()).isEqualTo("BIZ-01");
        assertThat(created.getFamily()).isEqualTo(ProductFamily.LOAN);
        assertThat(created.getCurrentVersionNo()).isNull();
        VersionResponse v1 = service.getVersion(created.getId(), 1, maker);
        assertThat(v1.getStatus()).isEqualTo(VersionStatus.DRAFT);
        assertThat(v1.getCurrency()).isEqualTo("TZS");
        assertThat(v1.getAllocationOrder()).containsExactly(AllocationComponent.PENALTIES, AllocationComponent.FEES,
                AllocationComponent.INTEREST, AllocationComponent.PRINCIPAL);
        assertThat(v1.getLoanTerms().getDaysInYear()).isEqualTo(365);
        assertThat(changes).singleElement().satisfies(c -> assertThat(c.getAfter()).contains("\"defaultRate\":24"));
    }

    @Test
    void refusesTermsThatDoNotFitTheFamilyOrEachOther() {
        VersionRequest savingsOnLoan = loanTerms();
        savingsOnLoan.setSavingsTerms(savingsTerms());
        savingsOnLoan.getLoanTerms().setMinAmount(new BigDecimal("9000000"));
        savingsOnLoan.setFees(List.of(fee("MNT", FeeChargeTime.MONTHLY), fee("MNT", FeeChargeTime.UPFRONT)));

        assertThatThrownBy(() -> service.createProduct(new ProductRequest("X", "x", null, ProductCategory.SME, savingsOnLoan), maker))
                .hasMessageContaining("Savings terms do not apply")
                .hasMessageContaining("Minimum amount is above maximum amount")
                .hasMessageContaining("MONTHLY does not apply to LOAN")
                .hasMessageContaining("used twice");

        VersionRequest locked = new VersionRequest();
        locked.setSavingsTerms(savingsTerms()); // no term
        locked.getSavingsTerms().setWithdrawalsAllowed(true);
        assertThatThrownBy(() -> service.createProduct(new ProductRequest("LK", "Locked", null, ProductCategory.LOCKED_SAVINGS, locked), maker))
                .hasMessageContaining("Give the minimum and maximum term").hasMessageContaining("cannot allow withdrawals");
    }

    @Test
    void submissionNeedsASimulationOfTheLatestChangesAndCompleteGlMapping() {
        UUID id = service.createProduct(new ProductRequest("BIZ", "Biashara", null, ProductCategory.INDIVIDUAL_BUSINESS, loanTerms()), maker).getId();
        VersionRequest unmapped = loanTerms();
        unmapped.setGlMappings(Map.of(GlRole.LOAN_PORTFOLIO, "1201"));
        service.updateVersion(id, 1, unmapped, maker);

        assertThatThrownBy(() -> service.submit(id, 1, maker))
                .hasMessageContaining("Run a simulation").hasMessageContaining("GL accounts not mapped").hasMessageContaining("INTEREST_INCOME");

        service.updateVersion(id, 1, loanTerms(), maker);
        SimulationResult sim = service.simulate(id, 1, new SimulationRequest(new BigDecimal("1000000"), 12, RepaymentFrequency.MONTHLY, null, LocalDate.now(), null), maker);
        assertThat(sim.getApr()).isEqualByComparingTo("24.00");
        assertThat(sim.getSamplePostings()).anySatisfy(p -> {
            assertThat(p.getRole()).isEqualTo("LOAN_PORTFOLIO");
            assertThat(p.getAccount()).isEqualTo("1201");
        });
        // every sample journal balances
        Map<String, BigDecimal> net = new HashMap<>();
        sim.getSamplePostings().forEach(p -> net.merge(p.getEvent(), Optional.ofNullable(p.getDebit()).orElse(BigDecimal.ZERO)
                .subtract(Optional.ofNullable(p.getCredit()).orElse(BigDecimal.ZERO)), BigDecimal::add));
        assertThat(net.values()).allSatisfy(x -> assertThat(x).isEqualByComparingTo("0"));

        assertThat(service.submit(id, 1, maker).getStatus()).isEqualTo(VersionStatus.IN_REVIEW);
    }

    @Test
    void simulationOutsideTheProductTermsIsRefused() {
        UUID id = service.createProduct(new ProductRequest("BIZ", "Biashara", null, ProductCategory.INDIVIDUAL_BUSINESS, loanTerms()), maker).getId();

        assertThatThrownBy(() -> service.simulate(id, 1, new SimulationRequest(new BigDecimal("1"), 99, RepaymentFrequency.DAILY, new BigDecimal("80"), null, null), maker))
                .hasMessageContaining("amount, tenure, frequency, rate");
    }

    @Test
    void onlyADifferentUserPublishesAndTheNewVersionTakesOverFromItsDate() {
        UUID id = submitted(maker);
        assertThatThrownBy(() -> service.publish(id, 1, null, maker)).hasMessage("You cannot approve a change you made");

        VersionResponse v1 = service.publish(id, 1, null, checker);
        assertThat(v1.getStatus()).isEqualTo(VersionStatus.PUBLISHED);
        assertThat(service.getProduct(id, maker).getCurrentVersionNo()).isEqualTo(1);
        verify(eventPublisher).publishEvent(any(ProductLifecycleEvent.class));

        // version 2 from next month: version 1 keeps selling until the day before
        service.createVersion(id, maker);
        VersionRequest cheaper = loanTerms();
        cheaper.getLoanTerms().setDefaultRate(new BigDecimal("22"));
        service.updateVersion(id, 2, cheaper, maker);
        service.simulate(id, 2, null, maker);
        service.submit(id, 2, maker);
        LocalDate nextMonth = LocalDate.now().plusMonths(1);
        service.publish(id, 2, new PublishRequest(nextMonth, "Rate cut"), checker);

        ProductVersion first = versions.get(0);
        assertThat(first.getEffectiveTo()).isEqualTo(nextMonth.minusDays(1));
        assertThat(service.getProduct(id, maker).getCurrentVersionNo()).isEqualTo(1);
        assertThat(service.requireSellable(tenantId, id, null, nextMonth).getVersionNo()).isEqualTo(2);
        assertThat(first.getStatus()).isEqualTo(VersionStatus.PUBLISHED); // existing accounts keep it
    }

    @Test
    void overlappingEffectiveDatesAndPastDatesAreRejected() {
        UUID id = submitted(maker);
        LocalDate later = LocalDate.now().plusDays(10);
        service.publish(id, 1, new PublishRequest(later, null), checker);
        service.createVersion(id, maker);
        service.simulate(id, 2, null, maker);
        service.submit(id, 2, maker);

        assertThatThrownBy(() -> service.publish(id, 2, new PublishRequest(later, null), checker)).hasMessageContaining("choose a later date");
        assertThatThrownBy(() -> service.publish(id, 2, new PublishRequest(LocalDate.now().minusDays(1), null), checker)).hasMessageContaining("past");
    }

    @Test
    void pricingAboveTheInstitutionsCapsBlocksSubmission() {
        when(policyRepository.findByTenantId(tenantId)).thenReturn(Optional.of(new ProductPolicy(tenantId, new BigDecimal("30"), new BigDecimal("35"))));
        VersionRequest expensive = loanTerms();
        expensive.getLoanTerms().setMaxRate(new BigDecimal("36"));
        expensive.setFees(List.of(new ProductFee("PROC", FeeType.PROCESSING, FeeBasis.PERCENT, new BigDecimal("5"), FeeChargeTime.DEDUCTED_AT_DISBURSEMENT, null, false)));
        UUID id = service.createProduct(new ProductRequest("EXP", "Expensive", null, ProductCategory.EMERGENCY, expensive), maker).getId();
        SimulationResult sim = service.simulate(id, 1, null, maker);

        assertThat(sim.getWarnings()).anySatisfy(w -> assertThat(w).contains("above the cap of 30%"))
                .anySatisfy(w -> assertThat(w).contains("APR reaches"));
        assertThatThrownBy(() -> service.submit(id, 1, maker)).hasMessageContaining("above the cap");
    }

    @Test
    void rejectionReturnsTheDraftWithTheReviewersComment() {
        UUID id = submitted(maker);

        assertThatThrownBy(() -> service.reject(id, 1, "x", maker)).hasMessage("You cannot approve a change you made");
        VersionResponse back = service.reject(id, 1, "Insurance fee missing", checker);

        assertThat(back.getStatus()).isEqualTo(VersionStatus.DRAFT);
        assertThat(back.getReviewComment()).isEqualTo("Insurance fee missing");
    }

    @Test
    void publishedVersionsCannotBeEditedAndRetiredProductsAreNotSold() {
        UUID id = submitted(maker);
        service.publish(id, 1, null, checker);

        assertThatThrownBy(() -> service.updateVersion(id, 1, loanTerms(), maker)).hasMessageContaining("Only a draft");
        service.retire(id, "Replaced by BIZ-2", checker);
        assertThatThrownBy(() -> service.requireSellable(tenantId, id, null, LocalDate.now())).hasMessageContaining("retired");
        assertThatThrownBy(() -> service.createVersion(id, maker)).hasMessageContaining("retired");
        assertThat(versions.get(0).getStatus()).isEqualTo(VersionStatus.PUBLISHED);
    }

    @Test
    void aProductLimitedToSomeBranchesIsNotSoldElsewhere() {
        UUID mwanza = UUID.randomUUID();
        VersionRequest terms = loanTerms();
        terms.setAvailableOrgUnitIds(Set.of(mwanza));
        UUID id = service.createProduct(new ProductRequest("BIZ", "Biashara", null, ProductCategory.INDIVIDUAL_BUSINESS, terms), maker).getId();
        service.simulate(id, 1, null, maker);
        service.submit(id, 1, maker);
        service.publish(id, 1, null, checker);

        verify(orgUnitDirectory).requireOperatingUnit(tenantId, mwanza);
        assertThat(service.requireSellable(tenantId, id, mwanza, LocalDate.now()).getVersionNo()).isEqualTo(1);
        assertThatThrownBy(() -> service.requireSellable(tenantId, id, UUID.randomUUID(), LocalDate.now())).hasMessageContaining("not sold at this branch");
    }

    @Test
    void savingsSimulationProjectsInterestAndAnotherInstitutionsProductIsNotFound() {
        UUID id = service.createProduct(new ProductRequest("FD12", "Fixed Deposit", null, ProductCategory.FIXED_DEPOSIT, savingsOnly()), maker).getId();

        SimulationResult sim = service.simulate(id, 1, new SimulationRequest(new BigDecimal("1000000"), 12, null, null, null, null), maker);

        assertThat(sim.getProjection()).hasSize(12);
        assertThat(sim.getTotalInterest()).isPositive();
        assertThatThrownBy(() -> service.getProduct(id, new AuthContext(UUID.randomUUID(), UUID.randomUUID(), null, "ADMIN")))
                .isInstanceOf(AfriException.class).hasMessage("Product not found");
    }

    @Test
    void anIslamicVersionNeedsTheShariaBoardsApprovalAndProfitThatCannotGrowWithTime() {
        VersionRequest daily = murabaha();
        daily.getLoanTerms().setInterestMethod(InterestMethod.DAILY_ACCRUAL);
        daily.getLoanTerms().setMoratoriumDays(30);
        assertThatThrownBy(() -> service.createProduct(new ProductRequest("MRB", "Murabaha", null, ProductCategory.ASSET_FINANCING, daily), maker))
                .hasMessageContaining("use FLAT").hasMessageContaining("moratorium");
        VersionRequest qard = murabaha();
        qard.getSharia().setContractType(IslamicContractType.QARD_HASAN);
        qard.setFees(List.of(new ProductFee("ADM", FeeType.PROCESSING, FeeBasis.PERCENT, new BigDecimal("1"), FeeChargeTime.UPFRONT, null, false)));
        assertThatThrownBy(() -> service.createProduct(new ProductRequest("QH", "Qard Hasan", null, ProductCategory.EMERGENCY, qard), maker))
                .hasMessageContaining("no profit").hasMessageContaining("flat fees");

        // no Sharia approval reference and late charges mapped to income: publishing is blocked
        VersionRequest unapproved = murabaha();
        unapproved.getSharia().setApprovalRef(null);
        unapproved.getGlMappings().put(GlRole.PENALTY_INCOME, "4300");
        UUID id = service.createProduct(new ProductRequest("MRB", "Murabaha", null, ProductCategory.ASSET_FINANCING, unapproved), maker).getId();
        SimulationResult sim = service.simulate(id, 1, new SimulationRequest(new BigDecimal("2000000"), 12, RepaymentFrequency.MONTHLY, null, LocalDate.now(), null), maker);
        assertThat(sim.getSamplePostings()).anySatisfy(p -> {
            assertThat(p.getEvent()).isEqualTo("MURABAHA_SALE");
            assertThat(p.getRole()).isEqualTo("DEFERRED_PROFIT");
            assertThat(p.getCredit()).isEqualByComparingTo("300000");
        });
        assertThat(sim.getSamplePostings()).noneMatch(p -> p.getEvent().equals("INTEREST_ACCRUAL"));
        assertThatThrownBy(() -> service.submit(id, 1, maker)).hasMessageContaining("Sharia board approval reference is missing")
                .hasMessageContaining("charity fund");

        service.updateVersion(id, 1, murabaha(), maker);
        service.simulate(id, 1, null, maker);
        service.submit(id, 1, maker);
        VersionResponse live = service.publish(id, 1, null, checker);
        assertThat(live.getSharia().getApprovalRef()).isEqualTo("SB-2026/14");
        assertThat(live.getSharia().getContractType()).isEqualTo(IslamicContractType.MURABAHA);
    }

    @Test
    void onlyAWithdrawalFeeNamesChannelsAndOnlyKnownOnes() {
        VersionRequest r = savingsOnly();
        ProductFee processing = new ProductFee("OPEN", FeeType.ACCOUNT_OPENING, FeeBasis.FLAT, new BigDecimal("1000"), FeeChargeTime.UPFRONT, null, false, "CARD");
        r.setFees(List.of(processing));
        assertThatThrownBy(() -> service.createProduct(new ProductRequest("SV1", "Akiba", null, ProductCategory.FIXED_DEPOSIT, r), maker)).hasMessageContaining("withdrawal fees only");
        r.setFees(List.of(new ProductFee("WD", FeeType.WITHDRAWAL, FeeBasis.FLAT, new BigDecimal("500"), FeeChargeTime.ON_EVENT, null, false, "cash, TELEPORT")));
        assertThatThrownBy(() -> service.createProduct(new ProductRequest("SV1", "Akiba", null, ProductCategory.FIXED_DEPOSIT, r), maker)).hasMessageContaining("the channels are");
        r.setFees(List.of(new ProductFee("WD", FeeType.WITHDRAWAL, FeeBasis.FLAT, new BigDecimal("500"), FeeChargeTime.ON_EVENT, null, false, "card, cash")));
        UUID id = service.createProduct(new ProductRequest("SV1", "Akiba", null, ProductCategory.FIXED_DEPOSIT, r), maker).getId();
        assertThat(service.getVersion(id, 1, maker).getFees().get(0).getChannels()).as("normalised").isEqualTo("CARD CASH");
    }

    @Test
    void ijaraIsPublishedOnTheLendingEngineButMudarabahIsNotALoanProduct() {
        VersionRequest ijara = murabaha();
        ijara.getSharia().setContractType(IslamicContractType.IJARA);
        UUID id = service.createProduct(new ProductRequest("IJ", "Ijara", null, ProductCategory.ASSET_FINANCING, ijara), maker).getId();
        service.simulate(id, 1, null, maker);
        org.assertj.core.api.Assertions.assertThatCode(() -> service.submit(id, 1, maker)).doesNotThrowAnyException();

        VersionRequest mudarabah = murabaha();
        mudarabah.getSharia().setContractType(IslamicContractType.MUDARABAH);
        UUID md = service.createProduct(new ProductRequest("MD", "Mudarabah", null, ProductCategory.ASSET_FINANCING, mudarabah), maker).getId();
        service.simulate(md, 1, null, maker);
        assertThatThrownBy(() -> service.submit(md, 1, maker)).hasMessageContaining("Mudarabah is not a loan product");
    }

    /** Cost 2,000,000 over 12 months at a 15% flat profit rate: a fixed profit of 300,000. */
    private static VersionRequest murabaha() {
        VersionRequest r = new VersionRequest();
        r.setLoanTerms(new LoanTerms(new BigDecimal("100000"), new BigDecimal("5000000"), 3, 24, InterestMethod.FLAT,
                new BigDecimal("15"), new BigDecimal("15"), new BigDecimal("15"), null, null, null, null, null));
        r.setRepaymentFrequencies(Set.of(RepaymentFrequency.MONTHLY));
        Map<GlRole, String> gl = new EnumMap<>(GlRole.class);
        gl.put(GlRole.LOAN_PORTFOLIO, "1270");
        gl.put(GlRole.INTEREST_RECEIVABLE, "1275");
        gl.put(GlRole.DEFERRED_PROFIT, "1276");
        gl.put(GlRole.INTEREST_INCOME, "4160");
        gl.put(GlRole.FEE_INCOME, "4200");
        gl.put(GlRole.CHARITY_FUND, "2730");
        gl.put(GlRole.INTEREST_SUSPENSE, "2420");
        gl.put(GlRole.LOAN_LOSS_PROVISION, "1290");
        gl.put(GlRole.WRITE_OFF_EXPENSE, "5300");
        r.setGlMappings(gl);
        r.setSharia(new ShariaTerms(IslamicContractType.MURABAHA, "SB-2026/14", LocalDate.now(), null));
        return r;
    }

    private UUID submitted(AuthContext ctx) {
        UUID id = service.createProduct(new ProductRequest("BIZ", "Biashara", null, ProductCategory.INDIVIDUAL_BUSINESS, loanTerms()), ctx).getId();
        service.simulate(id, 1, null, ctx);
        service.submit(id, 1, ctx);
        return id;
    }

    private static VersionRequest loanTerms() {
        VersionRequest r = new VersionRequest();
        r.setLoanTerms(new LoanTerms(new BigDecimal("100000"), new BigDecimal("5000000"), 3, 24, InterestMethod.DECLINING_EQUAL_INSTALMENT,
                new BigDecimal("18"), new BigDecimal("30"), new BigDecimal("24"), null, null, null, null, null));
        r.setRepaymentFrequencies(Set.of(RepaymentFrequency.MONTHLY, RepaymentFrequency.WEEKLY));
        Map<GlRole, String> gl = new EnumMap<>(GlRole.class);
        int code = 1201;
        for (GlRole role : GlRole.requiredFor(ProductFamily.LOAN)) gl.put(role, String.valueOf(code++));
        r.setGlMappings(gl);
        return r;
    }

    private static VersionRequest savingsOnly() {
        VersionRequest r = new VersionRequest();
        r.setSavingsTerms(savingsTerms());
        r.getSavingsTerms().setMinTermMonths(3);
        r.getSavingsTerms().setMaxTermMonths(24);
        r.getSavingsTerms().setInterestPostingFrequency(InterestPostingFrequency.AT_MATURITY);
        r.getSavingsTerms().setWithdrawalsAllowed(false);
        return r;
    }

    private static SavingsTerms savingsTerms() {
        SavingsTerms t = new SavingsTerms();
        t.setMinOpeningBalance(new BigDecimal("50000"));
        t.setInterestRate(new BigDecimal("8"));
        t.setWithholdingTaxRate(new BigDecimal("10"));
        return t;
    }

    private static ProductFee fee(String code, FeeChargeTime time) {
        return new ProductFee(code, FeeType.OTHER, FeeBasis.FLAT, new BigDecimal("1000"), time, null, false);
    }
}
