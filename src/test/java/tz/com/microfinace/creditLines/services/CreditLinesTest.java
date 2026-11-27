package tz.com.microfinace.creditLines.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.compliance.entities.AmlOutcome;
import tz.com.microfinace.compliance.services.TransactionMonitor;
import tz.com.microfinace.creditLines.entities.*;
import tz.com.microfinace.creditLines.repositories.*;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.notification.services.Notifier;
import tz.com.microfinace.savings.services.SavingsDirectory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CreditLinesTest {
    private final UUID tenantId = UUID.randomUUID(), customerId = UUID.randomUUID(), savingsId = UUID.randomUUID();
    private final AuthContext officer = ctx(), manager = ctx();
    private final Map<UUID, CreditLine> lines = new LinkedHashMap<>();
    private final List<LineTransaction> txs = new ArrayList<>();
    private final List<LineStatement> statements = new ArrayList<>();
    private final List<PostingService.Posting> postings = new ArrayList<>();
    private final SavingsDirectory savings = mock(SavingsDirectory.class);
    private CreditLines service;

    @BeforeEach
    void setUp() {
        CreditLineRepository lr = mock(CreditLineRepository.class);
        when(lr.save(any())).thenAnswer(inv -> put(lines, inv.getArgument(0)));
        when(lr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(lines.get(inv.getArgument(0))));
        when(lr.lock(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(lines.get(inv.getArgument(0))));
        when(lr.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(eq(tenantId), any())).thenAnswer(inv -> new ArrayList<>(lines.values()));
        LineTransactionRepository tr = mock(LineTransactionRepository.class);
        when(tr.save(any())).thenAnswer(inv -> { txs.add(inv.getArgument(0)); return inv.getArgument(0); });
        when(tr.findByLineIdAndReference(any(), any())).thenAnswer(inv -> txs.stream().filter(t -> t.getReference().equals(inv.getArgument(1))).findFirst());
        LineStatementRepository sr = mock(LineStatementRepository.class);
        when(sr.save(any())).thenAnswer(inv -> { LineStatement s = inv.getArgument(0); if (!statements.contains(s)) statements.add(s); return s; });
        when(sr.findByLineIdOrderByStatementDate(any())).thenAnswer(inv -> statements.stream().sorted(Comparator.comparing(LineStatement::getStatementDate)).toList());
        when(sr.existsByLineIdAndStatementDate(any(), any())).thenAnswer(inv -> statements.stream().anyMatch(s -> s.getStatementDate().equals(inv.getArgument(1))));
        CustomerService customers = mock(CustomerService.class);
        when(customers.getForProducts(tenantId, customerId)).thenReturn(new CustomerProductView(customerId, tenantId, "CU-1", "Asha", null, CustomerStatus.ACTIVE, null, null,
                UUID.randomUUID(), null, Set.of()));
        PostingService ps = mock(PostingService.class);
        when(ps.post(any())).thenAnswer(inv -> {
            postings.add(inv.getArgument(0));
            JournalResponse j = new JournalResponse();
            j.setId(UUID.randomUUID());
            return j;
        });
        LoanBook book = mock(LoanBook.class);
        when(book.channel(eq(tenantId), any(), any(), any(), anyBoolean(), any(), any())).thenAnswer(inv -> new LoanBook.ChannelLeg(inv.getArgument(2) == Channel.BANK ? "1130" : "1140", null, null));
        when(savings.customerOf(tenantId, savingsId)).thenReturn(customerId);
        TransactionMonitor aml = mock(TransactionMonitor.class);
        when(aml.check(any())).thenReturn(new TransactionMonitor.Decision(AmlOutcome.ALLOW, null, 0, List.of()));
        ReportService rs = mock(ReportService.class);
        when(rs.baseCurrency(tenantId)).thenReturn("TZS");
        service = new CreditLines(lr, tr, sr, mock(LineReviewRepository.class), customers, ps, mock(GlAccountDirectory.class), book, savings, aml, mock(Notifier.class),
                mock(PlatformTransactionManager.class), rs);
    }

    @Test
    void approvedLineDrawsWithinItsLimitAccruesDailyAndRepaysInterestFirst() {
        CreditLine l = service.propose(new CreditLines.ProposeRequest(customerId, new BigDecimal("1000000"), new BigDecimal("36.5"), 12, 6, BigDecimal.TEN,
                new BigDecimal("20000"), 25, 14, savingsId, "Shop restocking line"), officer);
        assertThatThrownBy(() -> service.drawdown(l.getId(), money("100000", "D1"), officer)).hasMessageContaining("PROPOSED");
        assertThatThrownBy(() -> service.decide(l.getId(), true, null, officer)).hasMessage("You cannot approve a change you made");
        service.decide(l.getId(), true, null, manager);
        service.drawdown(l.getId(), money("600000", "D1"), officer);
        assertThat(service.drawdown(l.getId(), money("600000", "D1"), officer).getAmount()).as("same reference: once").isEqualByComparingTo("600000");
        assertThatThrownBy(() -> service.drawdown(l.getId(), money("400001", "D2"), officer)).hasMessageContaining("Only 400000.00");
        assertThat(postings.get(0).lines()).extracting(PostingService.Line::accountCode).containsExactly("1250", "1140");

        // ten days at 36.5% a year on 600,000: 6,000
        l.setLastAccruedOn(LocalDate.now().minusDays(11));
        service.accrue(l, LocalDate.now().minusDays(1), null);
        assertThat(l.getInterestDue()).isEqualByComparingTo("6000.00");
        service.repay(l.getId(), new CreditLines.MoneyRequest(new BigDecimal("106000"), Channel.BANK, "R1", "BRANCH"), officer);
        assertThat(l.getInterestDue()).isEqualByComparingTo("0");
        assertThat(l.getDrawnPrincipal()).isEqualByComparingTo("500000");
        assertThat(l.available()).as("repayment restores the limit").isEqualByComparingTo("500000");
        assertThat(postings.get(postings.size() - 1).lines()).extracting(PostingService.Line::accountCode).containsExactly("1130", "1260", "1250");
        assertThat(CreditLines.minimumOf(new BigDecimal("500000"), new BigDecimal("4000"), BigDecimal.TEN, new BigDecimal("20000"))).isEqualByComparingTo("54000");
        assertThat(CreditLines.minimumOf(new BigDecimal("10000"), BigDecimal.ZERO, BigDecimal.TEN, new BigDecimal("20000"))).as("never more than owed").isEqualByComparingTo("10000");
    }

    @Test
    void aMissedMinimumFreezesDrawdownsUntilItIsPaidAndAutoRepayTakesWhatSavingsHold() {
        CreditLine l = service.propose(new CreditLines.ProposeRequest(customerId, new BigDecimal("1000000"), BigDecimal.ZERO, 12, 6, BigDecimal.TEN,
                BigDecimal.ZERO, 25, 14, null, "Line"), officer);
        service.decide(l.getId(), true, null, manager);
        service.drawdown(l.getId(), money("500000", "D1"), officer);
        // the first statement day (the 25th) after today's drawdown, whatever day of the month the test runs
        LocalDate statementDay = LocalDate.now().withDayOfMonth(25);
        if (!statementDay.isAfter(LocalDate.now())) statementDay = statementDay.plusMonths(1);
        service.endOfDay(l, statementDay, null);
        assertThat(statements).singleElement().satisfies(s -> assertThat(s.getMinimumDue()).isEqualByComparingTo("50000.00"));
        service.endOfDay(l, statementDay.plusDays(15), null); // a day after the due date
        assertThat(l.getStatus()).isEqualTo(CreditLine.Status.FROZEN);
        assertThat(l.getDpd()).isEqualTo(1);
        assertThatThrownBy(() -> service.drawdown(l.getId(), money("1000", "D2"), officer)).hasMessageContaining("FROZEN");
        service.repay(l.getId(), new CreditLines.MoneyRequest(new BigDecimal("50000"), Channel.MOBILE_MONEY, "R1", "APP"), officer);
        assertThat(l.getStatus()).isEqualTo(CreditLine.Status.ACTIVE);
        assertThat(statements.get(0).getStatus()).isEqualTo(LineStatement.Status.PAID);

        // with auto-repay: the next minimum is taken from savings on its due date, as far as the balance goes
        l.setAutoRepayAccountId(savingsId);
        when(savings.balance(tenantId, savingsId)).thenReturn(Optional.of(new SavingsDirectory.AccountBalance(new BigDecimal("30000"), "TZS")));
        LocalDate next = statementDay.plusMonths(1);
        service.endOfDay(l, next, null);
        service.endOfDay(l, next.plusDays(14), null);
        verify(savings).offsetForLoan(eq(tenantId), eq(savingsId), eq(new BigDecimal("30000.00")), eq(l.getLineNo()), any(), any());
        assertThat(l.getDrawnPrincipal()).isEqualByComparingTo("420000");
        when(savings.balance(tenantId, savingsId)).thenReturn(Optional.of(new SavingsDirectory.AccountBalance(BigDecimal.ZERO, "TZS"))); // emptied; tried again daily
        service.endOfDay(l, next.plusDays(15), null);
        assertThat(l.getStatus()).as("15,000 of the 45,000 minimum still missing").isEqualTo(CreditLine.Status.FROZEN);
        assertThat(service.recommend(l).decision()).isEqualTo(LineReview.Decision.DECREASE);
    }

    private static CreditLines.MoneyRequest money(String amount, String ref) {
        return new CreditLines.MoneyRequest(new BigDecimal(amount), Channel.MOBILE_MONEY, ref, "BRANCH");
    }

    private static <T extends BaseEntity<UUID>> T put(Map<UUID, T> store, T e) {
        if (e.getId() == null) e.setId(UUID.randomUUID());
        if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now());
        store.put(e.getId(), e);
        return e;
    }

    private AuthContext ctx() {
        return new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    }
}
