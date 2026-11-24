package tz.com.microfinace.customer.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.entities.BranchTransfer;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.customer.repositories.BranchTransferRepository;
import tz.com.microfinace.customer.repositories.CustomerRepository;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BranchTransferServiceTest {
    private final UUID tenantId = UUID.randomUUID(), from = UUID.randomUUID(), to = UUID.randomUUID();
    private final AuthContext officer = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"), manager = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Customer customer = new Customer();
    private final Map<UUID, BranchTransfer> transfers = new HashMap<>();
    private final List<PostingService.Posting> postings = new ArrayList<>();
    private final List<String> updates = new ArrayList<>();
    private long pendingWithdrawals = 0;
    private BranchTransferService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        customer.setId(UUID.randomUUID());
        customer.setTenantId(tenantId);
        customer.setBranchId(from);
        customer.setCustomerNo("CU-100");
        CustomerRepository cr = mock(CustomerRepository.class);
        when(cr.findByIdAndTenantId(customer.getId(), tenantId)).thenReturn(Optional.of(customer));
        BranchTransferRepository tr = mock(BranchTransferRepository.class);
        when(tr.save(any())).thenAnswer(i -> { BranchTransfer t = i.getArgument(0); if (t.getId() == null) t.setId(UUID.randomUUID()); transfers.put(t.getId(), t); return t; });
        when(tr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(transfers.get(i.getArgument(0))));
        when(tr.existsByTenantIdAndCustomerIdAndStatus(eq(tenantId), any(), any())).thenAnswer(i -> transfers.values().stream()
                .anyMatch(t -> t.getCustomerId().equals(i.getArgument(1)) && t.getStatus() == i.getArgument(2)));
        PostingService ps = mock(PostingService.class);
        when(ps.post(any())).thenAnswer(i -> { postings.add(i.getArgument(0)); JournalResponse j = new JournalResponse(); j.setId(UUID.randomUUID()); return j; });

        EntityManager em = mock(EntityManager.class);
        when(em.createQuery(anyString(), eq(Long.class))).thenAnswer(i -> {
            String jpql = i.getArgument(0);
            TypedQuery<Long> q = mock(TypedQuery.class);
            when(q.setParameter(anyString(), any())).thenReturn(q);
            when(q.getSingleResult()).thenReturn(jpql.contains("from OrgUnit") ? 1L : jpql.contains("SavingsTransaction") ? pendingWithdrawals : 0L);
            return q;
        });
        when(em.createQuery(anyString(), eq(Object[].class))).thenAnswer(i -> {
            TypedQuery<Object[]> q = mock(TypedQuery.class);
            when(q.setParameter(anyString(), any())).thenReturn(q);
            when(q.getResultList()).thenReturn(List.of(
                    new Object[]{"1210", "TZS", new BigDecimal("800000"), new BigDecimal("800000")},     // loan portfolio
                    new Object[]{"2100", "TZS", new BigDecimal("-350000"), new BigDecimal("-350000")},   // savings (credit balance)
                    new Object[]{"2110", "USD", new BigDecimal("-100.00"), new BigDecimal("-260000")},   // USD savings at its booked base
                    new Object[]{"1220", "TZS", BigDecimal.ZERO, BigDecimal.ZERO}));
            return q;
        });
        when(em.createQuery(anyString())).thenAnswer(i -> {
            updates.add(i.getArgument(0));
            Query q = mock(Query.class);
            when(q.setParameter(anyString(), any())).thenReturn(q);
            when(q.executeUpdate()).thenReturn(1);
            return q;
        });
        service = new BranchTransferService(tr, cr, ps, mock(tz.com.microfinace.accounting.services.GlAccountDirectory.class));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "entityManager", em);
    }

    @Test
    void approvalMovesTheAccountsAndTheBalanceSheetBalancesInOneJournalPerCurrency() {
        BranchTransfer t = service.request(new BranchTransferService.TransferRequest(customer.getId(), to, null, "Moved to Mwanza"), officer);
        assertThatThrownBy(() -> service.decide(t.getId(), true, null, officer)).hasMessageContaining("cannot approve a change you made");
        service.decide(t.getId(), true, null, manager);

        assertThat(t.getStatus()).isEqualTo(BranchTransfer.Status.COMPLETED);
        assertThat(customer.getBranchId()).isEqualTo(to);
        assertThat(updates).hasSize(4);
        assertThat(postings).extracting(PostingService.Posting::currency).containsExactly("TZS", "USD");
        PostingService.Posting tzs = postings.get(0);
        assertThat(tzs.lines()).hasSize(6); // the zero balance does not move; two inter-branch lines
        // each branch balances on its own: the old one is owed the 450,000 net it handed over
        for (UUID branch : List.of(from, to)) {
            BigDecimal perBranch = tzs.lines().stream().filter(l -> branch.equals(l.orgUnitId()))
                    .map(l -> Optional.ofNullable(l.debit()).orElse(BigDecimal.ZERO).subtract(Optional.ofNullable(l.credit()).orElse(BigDecimal.ZERO))).reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(perBranch).isZero();
        }
        assertThat(tzs.lines().get(4).accountCode()).isEqualTo("1320");
        assertThat(tzs.lines().get(4).debit()).isEqualByComparingTo("450000");
        PostingService.Line portfolioOut = tzs.lines().get(0), portfolioIn = tzs.lines().get(1);
        assertThat(portfolioOut.orgUnitId()).isEqualTo(from);
        assertThat(portfolioOut.credit()).isEqualByComparingTo("800000");
        assertThat(portfolioIn.orgUnitId()).isEqualTo(to);
        assertThat(portfolioIn.debit()).isEqualByComparingTo("800000");
        PostingService.Line usdIn = postings.get(1).lines().get(1);
        assertThat(usdIn.credit()).isEqualByComparingTo("100.00");
        assertThat(usdIn.baseCredit()).isEqualByComparingTo("260000");
        for (PostingService.Posting p : postings) {
            BigDecimal net = p.lines().stream().map(l -> Optional.ofNullable(l.debit()).orElse(BigDecimal.ZERO).subtract(Optional.ofNullable(l.credit()).orElse(BigDecimal.ZERO)))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(net).isZero();
        }
        assertThat(t.getMoved()).contains("3 ledger balance(s)");
    }

    @Test
    void moneyInFlightAtTheOldBranchStopsTheTransfer() {
        BranchTransfer t = service.request(new BranchTransferService.TransferRequest(customer.getId(), to, null, "Moved"), officer);
        pendingWithdrawals = 1;
        assertThatThrownBy(() -> service.decide(t.getId(), true, null, manager)).hasMessageContaining("withdrawal is waiting");
        assertThat(customer.getBranchId()).isEqualTo(from);
        assertThatThrownBy(() -> service.request(new BranchTransferService.TransferRequest(customer.getId(), to, null, "again"), officer)).hasMessageContaining("already waiting");
    }
}
