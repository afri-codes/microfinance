package tz.com.microfinace.loans.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.entities.Loan;
import tz.com.microfinace.loans.entities.LoanInstalment;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.loans.repositories.LoanRepository;
import tz.com.microfinace.savings.services.SavingsDirectory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AutoSweepTest {
    private final UUID tenantId = UUID.randomUUID(), customerId = UUID.randomUUID(), accountId = UUID.randomUUID();
    private final SavingsDirectory savings = mock(SavingsDirectory.class);
    private final LoanRepository loans = mock(LoanRepository.class);
    private final LoanInstalmentRepository instalments = mock(LoanInstalmentRepository.class);
    private final LoanService loanService = mock(LoanService.class);
    private final AutoSweep sweep = new AutoSweep(savings, loans, instalments, loanService, null);

    private Loan loan(String no, int monthsAgo, String overdue, String notYetDue) {
        Loan l = new Loan();
        l.setId(UUID.randomUUID());
        l.setLoanNo(no);
        l.setCurrency("TZS");
        l.setDisbursedOn(LocalDate.now().minusMonths(monthsAgo));
        LoanInstalment past = new LoanInstalment(), future = new LoanInstalment();
        past.setDueDate(LocalDate.now().minusDays(3));
        past.setPrincipalDue(new BigDecimal(overdue));
        future.setDueDate(LocalDate.now().plusDays(27));
        future.setPrincipalDue(new BigDecimal(notYetDue));
        when(instalments.findByLoanIdOrderByNumber(l.getId())).thenReturn(List.of(past, future));
        return l;
    }

    @Test
    void aDepositPaysOverdueInstalmentsOldestLoanFirstUpToWhatIsAvailable() {
        Loan older = loan("LN-OLD", 6, "30000", "50000"), newer = loan("LN-NEW", 2, "40000", "50000");
        when(loans.findByTenantIdAndCustomerIdAndStatus(tenantId, customerId, LoanStatus.ACTIVE)).thenReturn(List.of(newer, older));
        when(savings.sweepSource(tenantId, accountId)).thenReturn(Optional.of(new SavingsDirectory.SweepSource(accountId, "SA-1", customerId, "TZS", new BigDecimal("50000"))));
        assertThat(sweep.sweep(tenantId, accountId)).isEqualByComparingTo("50000");
        verify(savings).offsetForLoan(eq(tenantId), eq(accountId), argThat(a -> a.compareTo(new BigDecimal("30000")) == 0), eq("LN-OLD"), anyString(), isNull());
        verify(loanService).repay(eq(newer.getId()), argThat((RepaymentRequest r) -> r.getAmount().compareTo(new BigDecimal("20000")) == 0 && r.getChannel() == Channel.SAVINGS_OFFSET),
                anyString(), argThat(c -> c.userId() == null && tenantId.equals(c.tenantId())));
    }

    @Test
    void nothingIsSweptWithoutTheInstruction() {
        when(savings.sweepSource(tenantId, accountId)).thenReturn(Optional.empty());
        assertThat(sweep.sweep(tenantId, accountId)).isZero();
        verifyNoInteractions(loanService);
    }
}
