package tz.com.microfinace.bnpl.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.bnpl.entities.*;
import tz.com.microfinace.bnpl.repositories.*;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.loans.dto.LoanResponse;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.openBanking.entities.ApiClient;
import tz.com.microfinace.openBanking.repositories.ApiClientRepository;
import tz.com.microfinace.openBanking.services.Webhooks;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.*;
import tz.com.microfinace.product.services.ProductCatalog;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BnplTest {
    private final UUID tenantId = UUID.randomUUID(), customerId = UUID.randomUUID(), userId = UUID.randomUUID();
    private final AuthContext ops = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"), manager = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, BnplMerchant> merchants = new HashMap<>();
    private final Map<UUID, BnplCheckout> checkouts = new LinkedHashMap<>();
    private final Map<UUID, BnplRefund> refunds = new LinkedHashMap<>();
    private final Map<UUID, BnplSettlement> settlements = new LinkedHashMap<>();
    private final Map<UUID, String> loanStatus = new HashMap<>();
    private final Map<UUID, BigDecimal> owed = new HashMap<>();
    private final List<PostingService.Posting> postings = new ArrayList<>();
    private final LoanApplicationService applications = mock(LoanApplicationService.class);
    private final LoanService loans = mock(LoanService.class);
    private final Webhooks webhooks = mock(Webhooks.class);
    private final VersionResponse product = new VersionResponse();
    private Bnpl service;
    private BnplMerchant merchant;

    @BeforeEach
    void setUp() {
        BnplMerchantRepository mr = mock(BnplMerchantRepository.class);
        stub(mr, merchants);
        when(mr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(merchants.get(i.getArgument(0))));
        when(mr.findByTenantIdOrderByName(tenantId)).thenAnswer(i -> new ArrayList<>(merchants.values()));
        BnplCheckoutRepository cr = mock(BnplCheckoutRepository.class);
        stub(cr, checkouts);
        when(cr.findByTenantIdAndCode(eq(tenantId), any())).thenAnswer(i -> checkouts.values().stream().filter(c -> c.getCode().equals(i.getArgument(1))).findFirst());
        when(cr.findByIdAndMerchantId(any(), any())).thenAnswer(i -> Optional.ofNullable(checkouts.get(i.getArgument(0))));
        when(cr.findByMerchantIdAndOrderRef(any(), any())).thenAnswer(i -> checkouts.values().stream().filter(c -> c.getOrderRef().equals(i.getArgument(1))).findFirst());
        when(cr.findByTenantIdAndCustomerIdAndStatus(eq(tenantId), eq(customerId), any())).thenAnswer(i -> checkouts.values().stream()
                .filter(c -> customerId.equals(c.getCustomerId()) && c.getStatus() == i.getArgument(2)).toList());
        when(cr.findByMerchantIdAndStatusAndSettlementIdIsNull(any(), any())).thenAnswer(i -> checkouts.values().stream()
                .filter(c -> c.getStatus() == i.getArgument(1) && c.getSettlementId() == null).toList());
        when(cr.findBySettlementId(any())).thenAnswer(i -> checkouts.values().stream().filter(c -> i.getArgument(0).equals(c.getSettlementId())).toList());
        BnplRefundRepository fr = mock(BnplRefundRepository.class);
        stub(fr, refunds);
        when(fr.findByMerchantIdAndSettlementIdIsNull(any())).thenAnswer(i -> refunds.values().stream().filter(f -> f.getSettlementId() == null).toList());
        when(fr.findByCheckoutIdAndMerchantRef(any(), any())).thenReturn(Optional.empty());
        BnplSettlementRepository sr = mock(BnplSettlementRepository.class);
        stub(sr, settlements);
        when(sr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(settlements.get(i.getArgument(0))));
        BnplSettingsRepository settings = mock(BnplSettingsRepository.class);
        when(settings.findByTenantId(tenantId)).thenReturn(Optional.empty());
        PostingService posting = mock(PostingService.class);
        when(posting.post(any())).thenAnswer(i -> { postings.add(i.getArgument(0)); JournalResponse j = new JournalResponse(); j.setId(UUID.randomUUID()); return j; });
        LoanBook book = mock(LoanBook.class);
        when(book.channel(any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(new LoanBook.ChannelLeg("1130", null, null));
        ApiClientRepository clients = mock(ApiClientRepository.class);
        when(clients.findByClientId(any())).thenReturn(Optional.of(new ApiClient()));
        product.setProductName("Lipa Polepole");
        product.setCategory(ProductCategory.BNPL);
        product.setCurrency("TZS");
        product.setRepaymentFrequencies(Set.of(RepaymentFrequency.MONTHLY));
        product.setLoanTerms(new LoanTerms(new BigDecimal("20000"), new BigDecimal("2000000"), 2, 6, InterestMethod.FLAT, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                365, 0, 0, 0, false));
        product.setFees(List.of());
        ProductCatalog catalog = mock(ProductCatalog.class);
        when(catalog.requireSellable(eq(tenantId), any(), any(), any())).thenReturn(product);
        service = new Bnpl(mr, settings, cr, fr, sr, applications, loans, book, catalog, posting, mock(GlAccountDirectory.class), clients, webhooks, mock(tz.com.microfinace.fieldOps.services.OrgUnitDirectory.class));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "entityManager", entityManager());

        merchant = new BnplMerchant();
        merchant.setId(UUID.randomUUID());
        merchant.setTenantId(tenantId);
        merchant.setName("Duka Online");
        merchant.setStatus(BnplMerchant.Status.ACTIVE);
        merchant.setProductId(UUID.randomUUID());
        merchant.setDiscountRate(new BigDecimal("3"));
        merchant.setMaxBasket(new BigDecimal("1500000"));
        merchant.setSettlementChannel(Channel.BANK);
        merchant.setClientId("cl_duka");
        merchant.setProposedBy(ops.userId());
        merchant.setBranchId(UUID.randomUUID());
        merchants.put(merchant.getId(), merchant);
        when(applications.instantLoan(any(), any())).thenAnswer(i -> {
            LoanApplicationService.InstantLoanRequest r = i.getArgument(0);
            LoanResponse l = new LoanResponse();
            l.setId(UUID.randomUUID());
            l.setLoanNo("LN-" + l.getId().toString().substring(0, 6));
            loanStatus.put(l.getId(), "ACTIVE");
            owed.put(l.getId(), r.amount());
            return l;
        });
    }

    @Test
    void theLimitGrowsWithEachPlanRepaidAndAPlanIsGrantedOnlyWithinIt() {
        assertThat(service.limit(tenantId, customerId).available()).isEqualByComparingTo("200000");
        BnplCheckout big = service.createCheckout(merchant, new Bnpl.CheckoutRequest("ORD-1", new BigDecimal("250000"), "TZS", "Phone"));
        Bnpl.CustomerCheckout seen = service.open(tenantId, customerId, big.getCode());
        assertThat(seen.eligible()).isFalse();
        assertThat(seen.limit().reasons()).singleElement().asString().contains("above what you can spend now");
        assertThat(service.accept(tenantId, customerId, userId, big.getCode(), 2).status()).as("declined, and kept").isEqualTo(BnplCheckout.Status.DECLINED);
        verify(webhooks).send(any(), eq("bnpl.checkout.declined"), any());

        BnplCheckout c = service.createCheckout(merchant, new Bnpl.CheckoutRequest("ORD-2", new BigDecimal("150000"), null, "Shoes"));
        assertThat(service.createCheckout(merchant, new Bnpl.CheckoutRequest("ORD-2", new BigDecimal("150000"), null, "Shoes")).getId()).as("same order, same checkout")
                .isEqualTo(c.getId());
        seen = service.open(tenantId, customerId, "MFBNPL:SANDBOX:" + c.getCode());
        assertThat(seen.plans()).extracting(Bnpl.Plan::instalments).containsExactly(2, 3, 5, 6);
        assertThat(seen.plans().get(0).cost()).isEqualByComparingTo("0");
        assertThatThrownBy(() -> service.accept(tenantId, customerId, userId, c.getCode(), 4)).hasMessageContaining("Choose one of the plans");
        service.accept(tenantId, customerId, userId, c.getCode(), 3);
        assertThat(c.getStatus()).isEqualTo(BnplCheckout.Status.APPROVED);
        assertThat(c.getDiscountAmount()).isEqualByComparingTo("4500.00");
        assertThat(service.limit(tenantId, customerId).available()).isEqualByComparingTo("50000");

        loanStatus.put(c.getLoanId(), "CLOSED"); // repaid
        Bnpl.Limit l = service.limit(tenantId, customerId);
        assertThat(l.repaidPlans()).isEqualTo(1);
        assertThat(l.limit()).isEqualByComparingTo("300000");

        c.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        BnplCheckout old = service.createCheckout(merchant, new Bnpl.CheckoutRequest("ORD-3", new BigDecimal("10000"), null, null));
        old.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        assertThat(service.open(tenantId, customerId, old.getCode()).status()).isEqualTo(BnplCheckout.Status.EXPIRED);
    }

    @Test
    void refundsReduceThePlanAndTheMerchantIsSettledNetOfRefundsAndItsDiscount() {
        BnplCheckout a = approved("ORD-A", "150000"), b = approved("ORD-B", "100000");
        // the customer still owes 60,000 on b: a 100,000 return takes 60,000 off the plan and 40,000 is held for the customer
        owed.put(b.getLoanId(), new BigDecimal("60000"));
        BnplRefund f = service.refund(merchant, b.getId(), new Bnpl.RefundRequest(new BigDecimal("100000"), "Returned", "RF-1"));
        assertThat(f.getAppliedToPlan()).isEqualByComparingTo("60000");
        assertThat(f.getDueToCustomer()).isEqualByComparingTo("40000");
        verify(loans).repay(eq(b.getLoanId()), argThat((RepaymentRequest r) -> r.getChannel() == Channel.MERCHANT && r.getAmount().compareTo(new BigDecimal("60000")) == 0),
                any(), any());
        assertThat(postings).singleElement().satisfies(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly(LoanBook.MERCHANT_PAYABLE, "2410"));
        assertThatThrownBy(() -> service.refund(merchant, b.getId(), new Bnpl.RefundRequest(BigDecimal.ONE, "x", "RF-2"))).hasMessageContaining("At most 0");
        assertThat(service.balancesByLedgerAccount(tenantId).get(LoanBook.MERCHANT_PAYABLE + "|TZS")).isEqualByComparingTo("150000");

        BnplSettlement x = service.prepareSettlement(merchant.getId(), ops);
        assertThat(x.getGross()).isEqualByComparingTo("250000");
        assertThat(x.getRefunds()).isEqualByComparingTo("100000");
        assertThat(x.getDiscount()).isEqualByComparingTo("7500.00"); // 3% of the sales
        assertThat(x.getNet()).isEqualByComparingTo("142500.00");
        assertThatThrownBy(() -> service.paySettlement(x.getId(), "TRF-1", ops)).hasMessage("You cannot approve a change you made");
        postings.clear();
        service.paySettlement(x.getId(), "TRF-1", manager);
        assertThat(postings).singleElement().satisfies(p -> {
            assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly(LoanBook.MERCHANT_PAYABLE, "1130", "4250");
            assertThat(p.lines().get(0).debit()).isEqualByComparingTo("150000");
        });
        assertThat(service.balancesByLedgerAccount(tenantId)).isEmpty();
        assertThatThrownBy(() -> service.prepareSettlement(merchant.getId(), ops)).hasMessageContaining("Nothing to pay");
        verify(webhooks).send(any(), eq("bnpl.settlement.paid"), any());
    }

    private BnplCheckout approved(String order, String amount) {
        BnplCheckout c = service.createCheckout(merchant, new Bnpl.CheckoutRequest(order, new BigDecimal(amount), null, null));
        UUID loanId = UUID.randomUUID();
        c.setStatus(BnplCheckout.Status.APPROVED);
        c.setCustomerId(customerId);
        c.setLoanId(loanId);
        c.setDiscountAmount(new BigDecimal(amount).multiply(new BigDecimal("0.03")));
        loanStatus.put(loanId, "ACTIVE");
        owed.put(loanId, new BigDecimal(amount));
        return c;
    }

    @SuppressWarnings("unchecked")
    private EntityManager entityManager() {
        EntityManager em = mock(EntityManager.class);
        when(em.createQuery(anyString(), any(Class.class))).thenAnswer(inv -> {
            String jpql = inv.getArgument(0);
            Map<String, Object> params = new HashMap<>();
            TypedQuery<Object> q = mock(TypedQuery.class);
            when(q.setParameter(anyString(), any())).thenAnswer(i -> { params.put(i.getArgument(0), i.getArgument(1)); return q; });
            when(q.getSingleResult()).thenAnswer(i -> jpql.contains("sum(") ? owed.getOrDefault((UUID) params.get("id"), BigDecimal.ZERO)
                    .multiply("ACTIVE".equals(loanStatus.get((UUID) params.get("id"))) ? BigDecimal.ONE : BigDecimal.ZERO) : 0L);
            when(q.getResultStream()).thenAnswer(i -> java.util.stream.Stream.ofNullable(loanStatus.get((UUID) params.get("id"))));
            return q;
        });
        return em;
    }

    private static <T extends BaseEntity<UUID>> void stub(org.springframework.data.jpa.repository.JpaRepository<T, UUID> repo, Map<UUID, T> map) {
        when(repo.save(any())).thenAnswer(i -> { T e = i.getArgument(0); if (e.getId() == null) e.setId(UUID.randomUUID()); map.put(e.getId(), e); return e; });
        when(repo.saveAll(any())).thenAnswer(i -> i.getArgument(0));
        when(repo.findById(any())).thenAnswer(i -> Optional.ofNullable(map.get(i.getArgument(0))));
    }
}
