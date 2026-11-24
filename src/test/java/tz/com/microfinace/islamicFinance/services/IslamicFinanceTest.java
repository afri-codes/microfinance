package tz.com.microfinace.islamicFinance.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.LedgerBalances;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.islamicFinance.entities.CharityDistribution;
import tz.com.microfinace.islamicFinance.entities.MurabahaContract;
import tz.com.microfinace.islamicFinance.repositories.CharityDistributionRepository;
import tz.com.microfinace.islamicFinance.repositories.MurabahaContractRepository;
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.product.services.ProductCatalog;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class IslamicFinanceTest {
    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext officer = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"), manager = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, MurabahaContract> contracts = new HashMap<>();
    private final Map<UUID, CharityDistribution> distributions = new LinkedHashMap<>();
    private final List<PostingService.Posting> postings = new ArrayList<>();
    private final LedgerBalances ledger = mock(LedgerBalances.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private IslamicFinance service;

    @BeforeEach
    void setUp() {
        MurabahaContractRepository cr = mock(MurabahaContractRepository.class);
        when(cr.save(any())).thenAnswer(inv -> { MurabahaContract c = inv.getArgument(0); if (c.getId() == null) c.setId(UUID.randomUUID()); contracts.put(c.getId(), c); return c; });
        when(cr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(contracts.get(inv.getArgument(0))));
        when(cr.findFirstByTenantIdAndApplicationIdAndStatusNot(eq(tenantId), any(), any())).thenAnswer(inv -> contracts.values().stream()
                .filter(c -> c.getApplicationId().equals(inv.getArgument(1)) && c.getStatus() != inv.getArgument(2)).findFirst());
        CharityDistributionRepository dr = mock(CharityDistributionRepository.class);
        when(dr.save(any())).thenAnswer(inv -> { CharityDistribution d = inv.getArgument(0); if (d.getId() == null) d.setId(UUID.randomUUID()); distributions.put(d.getId(), d); return d; });
        when(dr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(distributions.get(inv.getArgument(0))));
        when(dr.findByTenantIdOrderByCreatedAtDesc(tenantId)).thenAnswer(inv -> new ArrayList<>(distributions.values()));
        PostingService posting = mock(PostingService.class);
        when(posting.post(any())).thenAnswer(inv -> { postings.add(inv.getArgument(0)); JournalResponse j = new JournalResponse(); j.setId(UUID.randomUUID()); return j; });
        LoanBook book = mock(LoanBook.class);
        when(book.channel(any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(new LoanBook.ChannelLeg("1130", null, null));
        ReportService reports = mock(ReportService.class);
        when(reports.baseCurrency(tenantId)).thenReturn("TZS");
        service = new IslamicFinance(cr, dr, mock(LoanApplicationService.class), mock(ProductCatalog.class), book, posting, mock(GlAccountDirectory.class), ledger,
                reports, events);
    }

    @Test
    void theAssetIsBoughtByTwoPeopleAndSoldOnlyOnceOwnedAtTheContractsPrice() {
        MurabahaContract c = contract(MurabahaContract.Status.PURCHASE_PENDING);
        c.setPurchaseRecordedBy(officer.userId());
        assertThatThrownBy(() -> service.requireSaleReady(tenantId, c.getApplicationId(), "MC-1", c.getCostPrice(), c.getProfitAmount()))
                .hasMessageContaining("must own the asset");
        assertThatThrownBy(() -> service.approvePurchase(c.getId(), "TRF-9", officer)).hasMessage("You cannot approve a change you made");

        service.approvePurchase(c.getId(), "TRF-9", manager);
        assertThat(c.getStatus()).isEqualTo(MurabahaContract.Status.ASSET_OWNED);
        assertThat(c.getOwner()).isEqualTo(MurabahaContract.Owner.INSTITUTION);
        assertThat(postings).singleElement().satisfies(p -> {
            assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly(LoanBook.MURABAHA_ASSETS, "1130");
            assertThat(p.lines().get(0).debit()).isEqualByComparingTo("2000000");
        });
        verify(events).publishEvent(any(IslamicFinance.AssetTransferred.class));

        assertThatThrownBy(() -> service.requireSaleReady(tenantId, c.getApplicationId(), "MC-2", c.getCostPrice(), c.getProfitAmount()))
                .hasMessageContaining("Reference the application's Murabaha contract MC-1");
        assertThatThrownBy(() -> service.requireSaleReady(tenantId, c.getApplicationId(), "MC-1", c.getCostPrice(), new BigDecimal("320000")))
                .hasMessageContaining("fixed profit 300000");
        service.requireSaleReady(tenantId, c.getApplicationId(), "mc-1", c.getCostPrice(), c.getProfitAmount());
        assertThatThrownBy(() -> service.cancel(c.getId(), "Changed mind", officer)).hasMessageContaining("cannot be cancelled");
    }

    @Test
    void theCharityFundIsGivenAwayByTwoPeopleAndNeverMoreThanItHolds() {
        when(ledger.balance(tenantId, IslamicFinance.CHARITY_FUND, null)).thenReturn(new BigDecimal("-30000"));
        assertThatThrownBy(() -> service.proposeDistribution(new IslamicFinance.DistributionRequest(new BigDecimal("40000"), "Mwanza orphanage", "School fees", null), officer))
                .hasMessageContaining("holds 30000");
        CharityDistribution d = service.proposeDistribution(new IslamicFinance.DistributionRequest(new BigDecimal("20000"), "Mwanza orphanage", "School fees", null), officer);
        assertThatThrownBy(() -> service.proposeDistribution(new IslamicFinance.DistributionRequest(new BigDecimal("20000"), "Clinic", "Medicine", null), officer))
                .as("20,000 is already promised").hasMessageContaining("holds 10000");
        assertThatThrownBy(() -> service.decideDistribution(d.getId(), true, "TRF-7", null, officer)).hasMessage("You cannot approve a change you made");
        service.decideDistribution(d.getId(), true, "TRF-7", "Approved by the Sharia compliance officer", manager);
        assertThat(d.getStatus()).isEqualTo(CharityDistribution.Status.PAID);
        assertThat(postings).singleElement().satisfies(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly("2730", "1130"));
    }

    private MurabahaContract contract(MurabahaContract.Status status) {
        MurabahaContract c = new MurabahaContract();
        c.setTenantId(tenantId);
        c.setContractNo("MC-1");
        c.setApplicationId(UUID.randomUUID());
        c.setCustomerId(UUID.randomUUID());
        c.setCurrency("TZS");
        c.setAssetDescription("Boxer 150cc motorcycle");
        c.setSupplierName("Mwanza Motors");
        c.setQuotationRef("Q-77");
        c.setQuotationFileId(UUID.randomUUID());
        c.setCostPrice(new BigDecimal("2000000"));
        c.setProfitAmount(new BigDecimal("300000"));
        c.setSalePrice(new BigDecimal("2300000"));
        c.setInstalments(12);
        c.setPurchaseInvoiceRef("INV-5");
        c.setStatus(status);
        c.setId(UUID.randomUUID());
        contracts.put(c.getId(), c);
        return c;
    }
}
