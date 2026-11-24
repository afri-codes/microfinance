package tz.com.microfinace.agency.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.DocumentManagement.entities.Upload;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.agency.entities.*;
import tz.com.microfinace.agency.repositories.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.UserService;
import tz.com.microfinace.cash.services.TellerCash;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.dto.TransactionResponse;
import tz.com.microfinace.savings.entities.TransactionStatus;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AgentServiceTest {
    final UUID tenantId = UUID.randomUUID(), branch = UUID.randomUUID(), account = UUID.randomUUID(), customer = UUID.randomUUID();
    final AuthContext manager = ctx(), approver = ctx(), teller = ctx(), operator = ctx();
    final Map<UUID, Agent> agents = new LinkedHashMap<>();
    final Map<UUID, AgentTransaction> txns = new LinkedHashMap<>();
    final Map<UUID, AgentFloatEntry> floats = new LinkedHashMap<>();
    final Map<UUID, AgentRiskEvent> risks = new LinkedHashMap<>();
    final Map<UUID, AgentCommission> commissions = new LinkedHashMap<>();
    final List<PostingService.Posting> postings = new ArrayList<>();
    final List<String> smsSent = new ArrayList<>();

    final AgentRepository agentRepo = mock(AgentRepository.class);
    final AgentTransactionRepository txnRepo = mock(AgentTransactionRepository.class);
    final AgentFloatEntryRepository floatRepo = mock(AgentFloatEntryRepository.class);
    final AgentRiskEventRepository riskRepo = mock(AgentRiskEventRepository.class);
    final AgentCommissionRepository commissionRepo = mock(AgentCommissionRepository.class);
    final SavingsService savings = mock(SavingsService.class);
    final SavingsDirectory savingsDirectory = mock(SavingsDirectory.class);
    final LoanBook loanBook = mock(LoanBook.class);
    final PostingService postingService = mock(PostingService.class);
    final CustomerService customers = mock(CustomerService.class);
    final FileService files = mock(FileService.class);
    final OfferSms sms = mock(OfferSms.class);
    final TenantService tenantService = mock(TenantService.class);

    final AgentService service = new AgentService(agentRepo, txnRepo, floatRepo, riskRepo, commissionRepo, savings, savingsDirectory, mock(LoanService.class),
            mock(LoanPortfolio.class), loanBook, postingService, mock(GlAccountDirectory.class), mock(TellerCash.class), customers, mock(OrgUnitDirectory.class),
            mock(UserService.class), files, sms, tenantService);

    AgentServiceTest() {
        stub(agentRepo, agents);
        when(agentRepo.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(agents.get(i.getArgument(0))));
        when(agentRepo.findByTenantIdOrderByCode(tenantId)).thenAnswer(i -> List.copyOf(agents.values()));
        stub(txnRepo, txns);
        when(txnRepo.saveAll(any())).thenAnswer(i -> i.getArgument(0));
        when(txnRepo.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(txns.get(i.getArgument(0))));
        when(txnRepo.findByAgentIdAndStatusAndCompletedAtBetween(any(), any(), any(), any())).thenAnswer(i -> txns.values().stream()
                .filter(t -> t.getAgentId().equals(i.getArgument(0)) && t.getStatus() == i.getArgument(1) && t.getCompletedAt() != null
                        && !t.getCompletedAt().isBefore(i.getArgument(2)) && t.getCompletedAt().isBefore(i.getArgument(3))).toList());
        when(txnRepo.findByAgentIdAndCreatedAtAfterOrderByCreatedAt(any(), any())).thenAnswer(i -> txns.values().stream().filter(t -> t.getAgentId().equals(i.getArgument(0))).toList());
        when(txnRepo.findByAgentIdOrderByCreatedAtDesc(any())).thenAnswer(i -> txns.values().stream().filter(t -> t.getAgentId().equals(i.getArgument(0))).toList());
        stub(floatRepo, floats);
        when(floatRepo.balance(any())).thenAnswer(i -> floats.values().stream().filter(f -> f.getAgentId().equals(i.getArgument(0))).map(AgentFloatEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        stub(riskRepo, risks);
        when(riskRepo.existsByTenantIdAndDedupeKey(eq(tenantId), any())).thenAnswer(i -> risks.values().stream().anyMatch(r -> r.getDedupeKey().equals(i.getArgument(1))));
        stub(commissionRepo, commissions);
        when(tenantService.getSettings(tenantId)).thenReturn(new TenantSettingsDto("TZS", null, null, null, null));
        when(files.getFileById(any(), any())).thenReturn(new Upload());
        when(savingsDirectory.customerOf(tenantId, account)).thenReturn(customer);
        when(customers.getContact(eq(tenantId), any())).thenReturn(new CustomerContactView(customer, "CU-1", "Asha", "Asha", "+255754000111", null, "en", CustomerStatus.ACTIVE));
        when(sms.configured()).thenReturn(true);
        doAnswer(i -> smsSent.add(i.getArgument(1))).when(sms).send(any(), any());
        when(loanBook.channel(any(), any(), any(), any(), anyBoolean(), any(), any())).thenAnswer(i -> new LoanBook.ChannelLeg("1120", branch, null));
        when(postingService.post(any())).thenAnswer(i -> { postings.add(i.getArgument(0)); JournalResponse j = new JournalResponse(); j.setId(UUID.randomUUID()); return j; });
        when(savings.deposit(any(), any(), any(), any())).thenAnswer(i -> { TransactionResponse r = new TransactionResponse(); r.setId(UUID.randomUUID()); r.setStatus(TransactionStatus.POSTED); return r; });
        when(savings.withdraw(any(), any(), any(), any())).thenAnswer(i -> { TransactionResponse r = new TransactionResponse(); r.setId(UUID.randomUUID()); r.setStatus(TransactionStatus.POSTED); return r; });
    }

    private Agent agent() {
        Agent a = service.create(new AgentService.AgentRequest("Mama Neema Shop", "BRN-1", "+255713000001", branch, operator.userId(), new BigDecimal("-6.8"),
                new BigDecimal("39.28"), UUID.randomUUID(), LocalDate.now(), new BigDecimal("2000000"), new BigDecimal("200000"), new BigDecimal("300000"),
                new BigDecimal("2000000"), new BigDecimal("1"), new BigDecimal("200"), new BigDecimal("2000")), manager);
        service.approve(a.getId(), approver);
        return a;
    }

    private AgentTransaction cashIn(Agent a, String amount) {
        AgentTransaction t = service.initiate(a.getId(), new AgentService.TransactionRequestDto(AgentTransaction.Type.CASH_IN, AgentTransaction.Purpose.SAVINGS_DEPOSIT,
                account, null, new BigDecimal(amount)), operator);
        return service.confirm(t.getId(), smsSent.get(smsSent.size() - 1).substring(5, 11), operator);
    }

    @Test
    void anAgentIsApprovedBySomeoneElseAndCashInMovesTheAccountAndTheFloatTogether() {
        Agent a = service.create(new AgentService.AgentRequest("Mama Neema Shop", null, "+255713000001", branch, operator.userId(), new BigDecimal("-6.8"),
                new BigDecimal("39.28"), null, null, new BigDecimal("2000000"), new BigDecimal("200000"), new BigDecimal("300000"), new BigDecimal("2000000"), null, null, null), manager);
        assertThatThrownBy(() -> service.approve(a.getId(), manager)).hasMessage("You cannot approve a change you made");
        assertThatThrownBy(() -> service.approve(a.getId(), approver)).hasMessageContaining("KYB");
        Agent ok = agent();
        assertThatThrownBy(() -> service.initiate(ok.getId(), new AgentService.TransactionRequestDto(AgentTransaction.Type.CASH_IN, AgentTransaction.Purpose.SAVINGS_DEPOSIT,
                account, null, new BigDecimal("50000")), operator)).hasMessageContaining("does not cover the cash-in");
        assertThatThrownBy(() -> service.topUp(ok.getId(), new AgentService.FloatRequest(new BigDecimal("500000"), Channel.CASH, null), operator)).hasMessageContaining("branch staff");
        service.topUp(ok.getId(), new AgentService.FloatRequest(new BigDecimal("500000"), Channel.CASH, null), teller);
        assertThat(postings).last().satisfies(j -> assertThat(j.lines()).extracting(PostingService.Line::accountCode).containsExactly("1120", "2490"));

        assertThatThrownBy(() -> service.initiate(ok.getId(), new AgentService.TransactionRequestDto(AgentTransaction.Type.CASH_IN, AgentTransaction.Purpose.SAVINGS_DEPOSIT,
                account, null, new BigDecimal("400000")), operator)).hasMessageContaining("limit of 300000 per transaction");
        AgentTransaction t = service.initiate(ok.getId(), new AgentService.TransactionRequestDto(AgentTransaction.Type.CASH_IN, AgentTransaction.Purpose.SAVINGS_DEPOSIT,
                account, null, new BigDecimal("50000")), operator);
        assertThat(smsSent).last().asString().contains("pay in TZS 50,000").contains("Mama Neema Shop");
        assertThatThrownBy(() -> service.confirm(t.getId(), "000000", operator)).hasMessageContaining("not right");
        service.confirm(t.getId(), smsSent.get(smsSent.size() - 1).substring(5, 11), operator);
        assertThat(t.getStatus()).isEqualTo(AgentTransaction.Status.COMPLETED);
        verify(savings).deposit(eq(account), argThat((TransactionRequest r) -> r.getChannel() == tz.com.microfinace.savings.entities.Channel.AGENT), any(), eq(operator));
        assertThat(service.view(ok.getId(), manager).floatBalance()).isEqualByComparingTo("450000");
        assertThat(t.getCommission()).isEqualByComparingTo("500"); // 1% of 50,000 within 200..2,000
        assertThat(smsSent).last().asString().startsWith("Receipt " + t.getTransactionNo());
    }

    @Test
    void splitTransactionsSuspendTheAgentAndCommissionIsPaidIntoTheFloat() {
        Agent a = agent();
        service.topUp(a.getId(), new AgentService.FloatRequest(new BigDecimal("1000000"), Channel.BANK, "TRF-1"), teller);
        cashIn(a, "150000");
        cashIn(a, "150000");
        cashIn(a, "150000"); // 450,000 for one customer in an hour, above the 300,000 limit per transaction
        assertThat(a.getStatus()).isEqualTo(Agent.Status.SUSPENDED);
        assertThat(risks.values()).extracting(AgentRiskEvent::getKind).contains(AgentRiskEvent.Kind.SPLIT_TRANSACTIONS);
        assertThatThrownBy(() -> service.initiate(a.getId(), new AgentService.TransactionRequestDto(AgentTransaction.Type.CASH_IN, AgentTransaction.Purpose.SAVINGS_DEPOSIT,
                account, null, BigDecimal.TEN), operator)).hasMessageContaining("SUSPENDED");

        txns.values().forEach(t -> t.setCompletedAt(t.getCompletedAt().minusMonths(1)));
        List<AgentCommission> paid = service.payCommissions(YearMonth.now().minusMonths(1), manager);
        assertThat(paid).singleElement().satisfies(c -> {
            assertThat(c.getTransactions()).isEqualTo(3);
            assertThat(c.getAmount()).isEqualByComparingTo("4500");
        });
        assertThat(postings).last().satisfies(j -> assertThat(j.lines()).extracting(PostingService.Line::accountCode).containsExactly("5450", "2490"));
        assertThat(service.payCommissions(YearMonth.now().minusMonths(1), manager)).as("once a month").isEmpty();
    }

    private AuthContext ctx() {
        return new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    }

    @SuppressWarnings("unchecked")
    static <T extends BaseEntity<UUID>> void stub(org.springframework.data.jpa.repository.JpaRepository<T, UUID> repo, Map<UUID, T> map) {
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
