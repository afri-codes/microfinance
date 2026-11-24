package tz.com.microfinace.loans.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.loans.dto.DisbursementRequest;
import tz.com.microfinace.loans.dto.RecommendationRequest;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.LoanScheduleVersionRepository;
import tz.com.microfinace.loans.repositories.LoanTrancheRepository;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TrancheServiceTest {
    private final LoanFixture f = new LoanFixture();
    private final Map<UUID, LoanTranche> tranches = new LinkedHashMap<>();
    private final TrancheService service;

    TrancheServiceTest() {
        LoanTrancheRepository tr = mock(LoanTrancheRepository.class);
        when(tr.save(any())).thenAnswer(i -> { LoanTranche t = i.getArgument(0); if (t.getId() == null) t.setId(UUID.randomUUID()); tranches.put(t.getId(), t); return t; });
        when(tr.findByIdAndTenantId(any(), eq(f.tenantId))).thenAnswer(i -> Optional.ofNullable(tranches.get(i.getArgument(0))));
        when(tr.findByLoanIdOrderByNumber(any())).thenAnswer(i -> tranches.values().stream().filter(t -> t.getLoanId().equals(i.getArgument(0))).toList());
        when(f.applicationRepository.findById(any())).thenAnswer(i -> Optional.ofNullable(f.applications.get(i.getArgument(0))));
        service = new TrancheService(f.applicationRepository, f.loanRepository, f.instalmentRepository, f.transactionRepository, mock(LoanScheduleVersionRepository.class),
                tr, f.book, f.productCatalog);
    }

    private Loan disbursedInTranches(String amount, String first) {
        UUID id = f.applicationService.create(f.request(amount, 12), f.officer).getId();
        f.applicationService.submit(id, f.officer);
        f.applicationService.recommend(id, new RecommendationRequest(true, "Construction in stages"), f.analyst);
        f.applicationService.approve(id, null, f.manager);
        service.plan(id, new TrancheService.PlanRequest(new BigDecimal(first)), f.officer);
        f.applicationService.accept(id, f.officer);
        f.applicationService.requestDisbursement(id, new DisbursementRequest(Channel.BANK, "TRF-1"), f.operations);
        return f.loans.get(f.applicationService.authoriseDisbursement(id, f.manager).getId());
    }

    private static BigDecimal principal(List<LoanInstalment> s) {
        return s.stream().map(LoanInstalment::getPrincipalDue).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void onlyProductsThatAllowTranchesArePaidInTranches() {
        UUID id = f.applicationService.create(f.request("2000000", 12), f.officer).getId();
        f.applicationService.submit(id, f.officer);
        f.applicationService.recommend(id, new RecommendationRequest(true, "ok"), f.analyst);
        f.applicationService.approve(id, null, f.manager);
        assertThatThrownBy(() -> service.plan(id, new TrancheService.PlanRequest(new BigDecimal("1000000")), f.officer)).hasMessageContaining("paid out at once");
        f.product.getLoanTerms().setTranchesAllowed(true);
        assertThatThrownBy(() -> service.plan(id, new TrancheService.PlanRequest(new BigDecimal("2000000")), f.officer)).hasMessageContaining("less than the approved");
    }

    @Test
    void theFirstTrancheMakesTheLoanAndTheNextIsPaidOnASecondPersonsApprovalOverTheRestOfTheSchedule() {
        f.product.getLoanTerms().setTranchesAllowed(true);
        Loan loan = disbursedInTranches("3000000", "1000000");
        assertThat(loan.getPrincipal()).isEqualByComparingTo("1000000");
        assertThat(principal(f.schedule(loan))).isEqualByComparingTo("1000000");
        assertThat(f.postings.get(f.postings.size() - 1).lines().stream().filter(l -> "1210".equals(l.accountCode())).findFirst().orElseThrow().debit())
                .isEqualByComparingTo("1000000");

        assertThatThrownBy(() -> service.request(loan.getId(), new TrancheService.TrancheRequest(new BigDecimal("2000001"), Channel.BANK, "TRF-2", "Walls up", null), f.officer))
                .hasMessageContaining("Only 2000000");
        LoanTranche t = service.request(loan.getId(), new TrancheService.TrancheRequest(new BigDecimal("1500000"), Channel.BANK, "TRF-2", "Walls up, inspected", null), f.officer);
        assertThat(t.getNumber()).isEqualTo(2);
        assertThatThrownBy(() -> service.decide(t.getId(), true, null, f.officer)).hasMessageContaining("cannot approve a change you made");
        int postingsBefore = f.postings.size();
        service.decide(t.getId(), true, null, f.manager);

        assertThat(t.getStatus()).isEqualTo(LoanTranche.Status.DISBURSED);
        assertThat(loan.getPrincipal()).isEqualByComparingTo("2500000");
        assertThat(principal(f.schedule(loan))).isEqualByComparingTo("2500000");
        assertThat(f.schedule(loan)).hasSize(12);
        assertThat(f.postings).hasSize(postingsBefore + 1);
        assertThat(f.balanced()).isTrue();
        TrancheService.TrancheView view = service.view(loan.getId(), f.officer);
        assertThat(view.undrawn()).isEqualByComparingTo("500000");
    }

    @Test
    void noTrancheWhileTheLoanIsInArrears() {
        f.product.getLoanTerms().setTranchesAllowed(true);
        Loan loan = disbursedInTranches("3000000", "1000000");
        LoanTranche t = service.request(loan.getId(), new TrancheService.TrancheRequest(new BigDecimal("500000"), Channel.BANK, "TRF-2", "Roof", null), f.officer);
        loan.setDpd(5);
        assertThatThrownBy(() -> service.decide(t.getId(), true, null, f.manager)).hasMessageContaining("in arrears");
    }
}
