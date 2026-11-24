package tz.com.microfinace.loans.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.loans.entities.ApplicationStatus;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ScoringFlowTest {

    @Test
    void anAutomatedDeclineRejectsAtSubmissionAndAReviewOverrideReopensIt() {
        LoanFixture f = new LoanFixture();
        doReturn(new ApplicationScoring.Outcome(UUID.randomUUID(), 380, "E", ApplicationScoring.Decision.AUTO_REJECT, "band E (below 450): declined automatically",
                List.of("You already have loans with several other lenders"), null)).when(f.scoring).assess(any(), any());
        UUID id = f.applicationService.create(f.request("1000000", 12), f.officer).getId();

        f.applicationService.submit(id, f.officer);

        assertThat(f.applications.get(id).getStatus()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(f.applications.get(id).getDecisionComment()).startsWith("Declined automatically: score 380, band E")
                .contains("several other lenders");
        verify(f.scoring).assess(argThat(in -> in.applicationId().equals(id) && in.loanCycle() == 1 && in.guarantorsAccepted() == 1
                && in.monthlyIncome().signum() > 0), eq(f.officer.userId()));

        f.applicationService.on(new ScoringReviewOverridden(f.tenantId, id, "Bureau out of date", f.manager.userId()));
        assertThat(f.applications.get(id).getStatus()).isEqualTo(ApplicationStatus.SUBMITTED);
        assertThat(f.applications.get(id).getDecisionComment()).contains("overturned on review");
    }

    @Test
    void aSystemRecommendationSkipsTheAnalystButAPersonApprovesAndTheDecisionIsReported() {
        LoanFixture f = new LoanFixture();
        doReturn(new ApplicationScoring.Outcome(UUID.randomUUID(), 790, "A", ApplicationScoring.Decision.AUTO_APPROVE, "band A: recommended by the system",
                List.of(), null)).when(f.scoring).assess(any(), any());
        UUID id = f.applicationService.create(f.request("1000000", 12), f.officer).getId();

        f.applicationService.submit(id, f.officer);
        assertThat(f.applications.get(id).getStatus()).isEqualTo(ApplicationStatus.RECOMMENDED);
        assertThat(f.applications.get(id).getCreditMemo()).startsWith("System recommendation: score 790, band A");

        f.applicationService.approve(id, null, f.manager);
        assertThat(f.applications.get(id).getStatus()).isEqualTo(ApplicationStatus.APPROVED);
        verify(f.scoring).humanDecision(f.tenantId, id, true, null, f.manager.userId());
    }
}
