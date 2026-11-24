package tz.com.microfinace.riskScoring.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.kyc.entities.RiskLevel;
import tz.com.microfinace.kyc.services.CustomerRiskDirectory;
import tz.com.microfinace.loans.services.ApplicationScoring;
import tz.com.microfinace.loans.services.DebtBurden;
import tz.com.microfinace.loans.services.ScoringReviewOverridden;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.services.Notifier;
import tz.com.microfinace.riskScoring.entities.Assessment;
import tz.com.microfinace.riskScoring.entities.HumanReview;
import tz.com.microfinace.riskScoring.entities.Scorecard;
import tz.com.microfinace.riskScoring.repositories.AssessmentRepository;
import tz.com.microfinace.riskScoring.repositories.HumanReviewRepository;
import tz.com.microfinace.riskScoring.repositories.ScorecardRepository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ScoringServiceTest {
    private final UUID tenantId = UUID.randomUUID(), customerId = UUID.randomUUID();
    private final AuthContext officer = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final AuthContext manager = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final ScorecardRepository scorecards = mock(ScorecardRepository.class);
    private final AssessmentRepository assessments = mock(AssessmentRepository.class);
    private final HumanReviewRepository reviews = mock(HumanReviewRepository.class);
    private final CustomerRiskDirectory risk = mock(CustomerRiskDirectory.class);
    private final CustomerService customers = mock(CustomerService.class);
    private final Notifier notifier = mock(Notifier.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final Map<UUID, Assessment> stored = new LinkedHashMap<>();
    private final Map<Integer, Scorecard> cards = new TreeMap<>();
    private ScoringService service;

    @BeforeEach
    void setUp() {
        when(risk.risk(tenantId, customerId)).thenReturn(new CustomerRiskDirectory.CustomerRisk(RiskLevel.LOW, false, false, false));
        when(customers.getContact(tenantId, customerId)).thenReturn(new CustomerContactView(customerId, "CU-1", "Asha Juma", "Asha", "+255712000001", null, "sw",
                CustomerStatus.ACTIVE));
        when(assessments.save(any())).thenAnswer(inv -> {
            Assessment a = inv.getArgument(0);
            if (a.getId() == null) a.setId(UUID.randomUUID());
            if (a.getCreatedAt() == null) a.setCreatedAt(LocalDateTime.now());
            stored.put(a.getId(), a);
            return a;
        });
        when(assessments.findById(any())).thenAnswer(inv -> Optional.ofNullable(stored.get(inv.getArgument(0))));
        when(assessments.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(stored.get(inv.getArgument(0))));
        when(assessments.findFirstByTenantIdAndApplicationIdOrderByCreatedAtDesc(eq(tenantId), any())).thenAnswer(inv -> stored.values().stream()
                .filter(a -> a.getApplicationId().equals(inv.getArgument(1))).reduce((x, y) -> y));
        when(reviews.save(any())).thenAnswer(inv -> {
            HumanReview h = inv.getArgument(0);
            if (h.getId() == null) h.setId(UUID.randomUUID());
            return h;
        });
        when(scorecards.save(any())).thenAnswer(inv -> {
            Scorecard s = inv.getArgument(0);
            cards.put(s.getVersion(), s);
            return s;
        });
        when(scorecards.findFirstByTenantIdAndStatusOrderByVersionDesc(eq(tenantId), any())).thenAnswer(inv -> cards.values().stream()
                .filter(s -> s.getStatus() == inv.getArgument(1)).reduce((x, y) -> y));
        when(scorecards.findFirstByTenantIdOrderByVersionDesc(tenantId)).thenAnswer(inv -> cards.values().stream().reduce((x, y) -> y));
        when(scorecards.findByTenantIdAndVersion(eq(tenantId), anyInt())).thenAnswer(inv -> Optional.ofNullable(cards.get((Integer) inv.getArgument(1))));
        service = new ScoringService(scorecards, assessments, reviews, risk, customers, notifier, events);
    }

    @Test
    void pointsBandsAndReasonsFollowTheScorecard() {
        ScoringModel.Config c = ScoringModel.defaults();
        Map<String, BigDecimal> strong = values(6, 5, 0, 40, 15, 0, 0, 120, 2, 0);
        ScoringModel.Score good = ScoringModel.score(c, strong);
        assertThat(good.score()).isEqualTo(400 + 50 + 50 + 60 + 45 + 60 + 30 + 30 + 40 + 25 + 20);
        assertThat(good.band()).isEqualTo("A");
        assertThat(good.reasons()).isEmpty();

        Map<String, BigDecimal> weak = values(1, 0, null, 0, 50, 3, 45, 0, 0, 2);
        ScoringModel.Score bad = ScoringModel.score(c, weak);
        assertThat(bad.band()).isEqualTo("E");
        assertThat(bad.reasons()).extracting(ScoringModel.Reason::code).hasSize(4)
                .containsExactly("ARREARS_ELSEWHERE", "HIGH_DEBT_SERVICE", "MANY_LENDERS", "SHORT_HISTORY"); // largest shortfalls first, distinct
        assertThat(bad.reasons().get(0).sw()).isEqualTo("Taarifa ya mikopo inaonyesha umechelewa kulipa kwa mkopeshaji mwingine");

        ScoringModel.Score noBureau = ScoringModel.score(c, values(5, 4, 0, 30, 10, null, null, 100, 2, 0)); // only the bureau is missing
        assertThat(noBureau.reasons()).extracting(ScoringModel.Reason::code).contains("NO_BUREAU_FILE").doesNotContain("MANY_LENDERS");

        BigDecimal[] afford = ScoringModel.affordability(new BigDecimal("1000000"), new BigDecimal("400000"), BigDecimal.ZERO, new BigDecimal("100000"),
                BigDecimal.valueOf(40), BigDecimal.valueOf(50), BigDecimal.valueOf(24), 12, 12);
        assertThat(afford[0]).isEqualByComparingTo("240000.00"); // 40% of 600,000 net; the debt limit leaves 400,000
        assertThat(afford[1]).isBetween(new BigDecimal("2530000"), new BigDecimal("2550000")); // 12 x 240,000 at 2% a month
    }

    @Test
    void withAutomatedDecisionsOffEverythingGoesToAPersonWithReasons() {
        ApplicationScoring.Outcome o = service.assess(input(1, 0, null, "0", burden("62", 4, 45, "BUREAU"), "0"), officer.userId());
        assertThat(o.band()).isEqualTo("E");
        assertThat(o.decision()).isEqualTo(ApplicationScoring.Decision.REVIEW);
        assertThat(o.decisionRule()).contains("automatic decline is off");
        assertThat(o.reasons()).first().asString().isEqualTo("The amount is more than your income can repay");
        Assessment a = stored.get(o.assessmentId());
        assertThat(a.getScorecardVersion()).isZero();
        assertThat(a.getInputs()).contains("\"OTHER_LENDERS\":3", "\"otherDebtSource\":\"BUREAU\"");
        verifyNoInteractions(notifier);
    }

    @Test
    void anApprovedScorecardDeclinesAutomaticallyAndTheCustomerCanAskForAPerson() {
        approveScorecard(true, true);
        ApplicationScoring.Input weak = input(1, 0, null, "0", burden("62", 4, 45, "BUREAU"), "0");
        ApplicationScoring.Outcome o = service.assess(weak, officer.userId());
        assertThat(o.decision()).isEqualTo(ApplicationScoring.Decision.AUTO_REJECT);
        assertThat(stored.get(o.assessmentId()).getScorecardVersion()).isEqualTo(1);
        verify(notifier).notify(eq(tenantId), eq(customerId), eq(NotificationEvent.LOAN_DECLINED), eq("DECLINED:" + o.assessmentId()),
                argThat(m -> m.get("reasons").contains("Kiasi hiki ni zaidi ya kile mapato yako yanaweza kulipa"))); // in Swahili, the customer's language
        assertThat(service.explain(o.assessmentId(), "en", officer).rightToReview()).contains("ask a person to review");

        HumanReview h = service.requestReview(o.assessmentId(), new ScoringService.ReviewRequest("BRANCH", "My business loan with Bank A is fully repaid"), officer);
        when(reviews.findByIdAndTenantId(h.getId(), tenantId)).thenReturn(Optional.of(h));
        assertThatThrownBy(() -> service.decideReview(h.getId(), new ScoringService.ReviewDecision(true, "Bank A loan closed"), officer))
                .hasMessage("You cannot approve a change you made");
        service.decideReview(h.getId(), new ScoringService.ReviewDecision(true, "Bank A clearance letter seen; bureau out of date"), manager);
        assertThat(h.getStatus()).isEqualTo(HumanReview.Status.OVERRIDDEN);
        assertThat(stored.get(o.assessmentId()).isOverridden()).isTrue();
        verify(events).publishEvent(any(ScoringReviewOverridden.class));
    }

    @Test
    void edgeCasesGoToAPersonEvenWhenTheScorecardWouldDecide() {
        approveScorecard(true, true);
        // the same weak file, but the customer is on a watch-list hit: a person decides
        when(risk.risk(tenantId, customerId)).thenReturn(new CustomerRiskDirectory.CustomerRisk(RiskLevel.LOW, false, true, false));
        ApplicationScoring.Outcome o = service.assess(input(1, 0, null, "0", burden("62", 4, 45, "BUREAU"), "0"), officer.userId());
        assertThat(o.decision()).isEqualTo(ApplicationScoring.Decision.REVIEW);
        assertThat(o.decisionRule()).contains("screening match or PEP");

        when(risk.risk(tenantId, customerId)).thenReturn(new CustomerRiskDirectory.CustomerRisk(RiskLevel.LOW, false, false, false));
        // a strong repeat customer is recommended; with debts the bureau shows but they did not declare, a person looks
        ApplicationScoring.Outcome strong = service.assess(input(6, 5, 0, "400000", burden("15", 1, 0, "BUREAU"), "0"), officer.userId());
        assertThat(strong.band()).isEqualTo("A");
        assertThat(strong.decision()).isEqualTo(ApplicationScoring.Decision.AUTO_APPROVE);
        DebtBurden.Result undeclared = new DebtBurden.Result(new BigDecimal("1500000"), BigDecimal.ZERO, new BigDecimal("300000"), new BigDecimal("90000"),
                new BigDecimal("26"), 2, "BUREAU", UUID.randomUUID(), "OK", List.of(), 0);
        ApplicationScoring.Outcome conflict = service.assess(input(6, 5, 0, "400000", undeclared, "0", BigDecimal.ZERO), officer.userId());
        assertThat(conflict.decision()).isEqualTo(ApplicationScoring.Decision.REVIEW);
        assertThat(conflict.decisionRule()).contains("declared debts differ from the credit bureau");
    }

    @Test
    void decisionsAgainstTheSystemNeedAReasonAndAreCounted() {
        approveScorecard(true, true);
        ApplicationScoring.Outcome strong = service.assess(input(6, 5, 0, "400000", burden("15", 1, 0, "BUREAU"), "0"), officer.userId());
        UUID application = stored.get(strong.assessmentId()).getApplicationId();
        assertThatThrownBy(() -> service.humanDecision(tenantId, application, false, " ", manager.userId())).hasMessageContaining("give the reason");
        service.humanDecision(tenantId, application, false, "Business closed last week (field visit)", manager.userId());
        assertThat(stored.get(strong.assessmentId())).satisfies(a -> {
            assertThat(a.isOverridden()).isTrue();
            assertThat(a.getHumanDecision()).isEqualTo("REJECTED");
        });
    }

    @Test
    void scorecardChangesNeedASecondPerson() {
        ScoringService.ScorecardView v = service.draft(new ScoringService.ScorecardDraft(ScoringModel.defaults(), "Calibrated on 2025 defaults"), officer);
        assertThat(v.version()).isEqualTo(1);
        assertThatThrownBy(() -> service.approve(1, officer)).hasMessage("You cannot approve a change you made");
        assertThat(service.approve(1, manager).status()).isEqualTo(Scorecard.Status.APPROVED);
        ScoringModel.Config broken = new ScoringModel.Config(400, ScoringModel.defaults().characteristics(), new ScoringModel.Cutoffs(500, 600, 550, 450),
                false, false, 70, 15);
        assertThatThrownBy(() -> service.draft(new ScoringService.ScorecardDraft(broken, "x"), officer)).hasMessageContaining("fall from A to D");
    }

    @Test
    void underModelGovernanceOnlyTheChampionScoresShadowsAreRecordedAndARollbackGoesRuleBased() {
        approveScorecard(true, true); // v1 declines automatically
        ScoringModel.Config d = ScoringModel.defaults();
        Scorecard v2 = new Scorecard();
        v2.setTenantId(tenantId);
        v2.setVersion(2);
        v2.setConfig(JsonMapper.builder().build().writeValueAsString(new ScoringModel.Config(d.basePoints() + 40, d.characteristics(), d.cutoffs(), false, true,
                d.bShareOfMaxPercent(), d.nearCutoffPoints())));
        cards.put(2, v2);
        ScorecardGovernance governance = mock(ScorecardGovernance.class);
        when(governance.select(tenantId)).thenReturn(Optional.of(new ScorecardGovernance.Selection(2, List.of(1), "CREDIT_SCORECARD")));
        service.setGovernance(governance);

        ApplicationScoring.Outcome o = service.assess(input(1, 0, null, "0", burden("62", 4, 45, "BUREAU"), "0"), officer.userId());
        Assessment a = stored.get(o.assessmentId());
        assertThat(a.getScorecardVersion()).as("the champion decides, not the latest approved scorecard").isEqualTo(2);
        assertThat(o.decision()).isEqualTo(ApplicationScoring.Decision.REVIEW);
        assertThat(a.getShadowScores()).contains("\"v1\"", "\"band\":\"E\"");
        verifyNoInteractions(notifier);

        when(governance.select(tenantId)).thenReturn(Optional.of(new ScorecardGovernance.Selection(null, List.of(), "model CREDIT rolled back")));
        ApplicationScoring.Outcome strong = service.assess(input(6, 5, 0, "400000", burden("15", 1, 0, "BUREAU"), "0"), officer.userId());
        assertThat(strong.decision()).as("no approved version: a person decides").isEqualTo(ApplicationScoring.Decision.REVIEW);
        assertThat(strong.decisionRule()).contains("rule-based scoring", "rolled back");
        assertThat(stored.get(strong.assessmentId()).getScorecardVersion()).isEqualTo(-1);

        when(governance.registered(tenantId)).thenReturn(true);
        service.draft(new ScoringService.ScorecardDraft(d, "Recalibrated"), officer);
        assertThatThrownBy(() -> service.approve(3, manager)).hasMessageContaining("model governance");
    }

    private void approveScorecard(boolean autoReject, boolean autoRecommend) {
        ScoringModel.Config d = ScoringModel.defaults();
        Scorecard s = new Scorecard();
        s.setTenantId(tenantId);
        s.setVersion(1);
        s.setStatus(Scorecard.Status.APPROVED);
        s.setConfig(JsonMapper.builder().build().writeValueAsString(new ScoringModel.Config(d.basePoints(), d.characteristics(), d.cutoffs(), autoReject,
                autoRecommend, d.bShareOfMaxPercent(), d.nearCutoffPoints())));
        cards.put(1, s);
    }

    /** The customer declared the debts the bureau shows. */
    private ApplicationScoring.Input input(int cycle, int repaid, Integer worstDpd, String savings, DebtBurden.Result burden, String collateral) {
        return input(cycle, repaid, worstDpd, savings, burden, collateral, burden == null ? BigDecimal.ZERO : burden.otherMonthly());
    }

    private ApplicationScoring.Input input(int cycle, int repaid, Integer worstDpd, String savings, DebtBurden.Result burden, String collateral, BigDecimal declared) {
        return new ApplicationScoring.Input(tenantId, UUID.randomUUID(), "LA-1", customerId, UUID.randomUUID(), new BigDecimal("1000000"), "TZS",
                new BigDecimal("24"), 12, 12, new BigDecimal("94560"), new BigDecimal("1500000"), new BigDecimal("600000"), declared, cycle, repaid,
                worstDpd, new BigDecimal(savings), new BigDecimal(collateral), 2, new BigDecimal("5000000"), BigDecimal.valueOf(40), BigDecimal.valueOf(50), burden);
    }

    private static DebtBurden.Result burden(String dsti, int lenders, int worstDpd, String source) {
        BigDecimal other = new BigDecimal(dsti).multiply(new BigDecimal("15000")).subtract(new BigDecimal("94560")).max(BigDecimal.ZERO);
        return new DebtBurden.Result(new BigDecimal("1500000"), BigDecimal.ZERO, other, new BigDecimal("94560"), new BigDecimal(dsti), lenders, source,
                UUID.randomUUID(), "OK", List.of(), worstDpd);
    }

    private static Map<String, BigDecimal> values(Integer cycle, Integer repaid, Integer dpd, Integer savingsPct, Integer dsti, Integer lenders, Integer bureauDpd,
                                                  Integer coverage, Integer guarantors, Integer kyc) {
        Map<String, BigDecimal> v = new HashMap<>();
        v.put("LOAN_CYCLE", n(cycle));
        v.put("REPAID_LOANS", n(repaid));
        v.put("WORST_DPD_HERE", n(dpd));
        v.put("SAVINGS_TO_LOAN_PCT", n(savingsPct));
        v.put("DEBT_SERVICE_PCT", n(dsti));
        v.put("OTHER_LENDERS", n(lenders));
        v.put("BUREAU_ARREARS_DAYS", n(bureauDpd));
        v.put("COLLATERAL_COVERAGE_PCT", n(coverage));
        v.put("GUARANTORS", n(guarantors));
        v.put("KYC_RISK", n(kyc));
        return v;
    }

    private static BigDecimal n(Integer i) {
        return i == null ? null : BigDecimal.valueOf(i);
    }
}
