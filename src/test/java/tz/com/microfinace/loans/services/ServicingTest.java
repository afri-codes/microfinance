package tz.com.microfinace.loans.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.loans.dto.DisbursementRequest;
import tz.com.microfinace.loans.dto.PayoffQuote;
import tz.com.microfinace.loans.dto.RecommendationRequest;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.LoanRestructureRepository;
import tz.com.microfinace.loans.repositories.LoanScheduleVersionRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Restructure (BP-24), top-up (BP-25), cooling-off (BP-65) and settlement offers (BP-28 step 7) on the in-memory loan book. */
class ServicingTest {

    private static BigDecimal sum(List<LoanInstalment> rows, java.util.function.Function<LoanInstalment, BigDecimal> f) {
        return rows.stream().map(f).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static RestructureService restructures(LoanFixture f, Map<UUID, LoanRestructure> stored, List<LoanScheduleVersion> versions) {
        LoanRestructureRepository repo = mock(LoanRestructureRepository.class);
        when(repo.save(any())).thenAnswer(inv -> { LoanRestructure x = inv.getArgument(0); if (x.getId() == null) x.setId(UUID.randomUUID()); stored.put(x.getId(), x); return x; });
        when(repo.findByIdAndTenantId(any(), eq(f.tenantId))).thenAnswer(inv -> Optional.ofNullable(stored.get(inv.getArgument(0))));
        when(repo.existsByTenantIdAndLoanIdAndStatusIn(eq(f.tenantId), any(), any())).thenAnswer(inv -> stored.values().stream()
                .anyMatch(x -> x.getLoanId().equals(inv.getArgument(1)) && ((Collection<?>) inv.getArgument(2)).contains(x.getStatus())));
        LoanScheduleVersionRepository versionRepo = mock(LoanScheduleVersionRepository.class);
        when(versionRepo.save(any())).thenAnswer(inv -> { versions.add(inv.getArgument(0)); return inv.getArgument(0); });
        when(versionRepo.findByLoanIdOrderByVersionNo(any())).thenAnswer(inv -> List.copyOf(versions));
        return new RestructureService(f.loanRepository, f.instalmentRepository, f.applicationRepository, repo, versionRepo, f.rulesRepository, f.book,
                f.productCatalog, customers(f), sms, f.eventPublisher, tenants(), f.fileService);
    }

    private static final OfferSms sms = mock(OfferSms.class);

    private static CustomerService customers(LoanFixture f) {
        CustomerService c = mock(CustomerService.class);
        when(c.getContact(any(), any())).thenReturn(new tz.com.microfinace.customer.dto.CustomerContactView(f.customerId, "CU-1", "Asha Juma", "Asha",
                "+255754000111", null, "en", tz.com.microfinace.customer.entities.CustomerStatus.ACTIVE));
        return c;
    }

    private static tz.com.microfinace.tenant.services.TenantService tenants() {
        tz.com.microfinace.tenant.services.TenantService t = mock(tz.com.microfinace.tenant.services.TenantService.class);
        tz.com.microfinace.tenant.dto.TenantResponse r = new tz.com.microfinace.tenant.dto.TenantResponse();
        r.setLegalName("Ziwa SACCOS");
        r.setContactPhone("+255700000000");
        when(t.getTenant(any())).thenReturn(r);
        return t;
    }

    private static TopUpService topUps(LoanFixture f, tz.com.microfinace.loans.repositories.TopUpOfferRepository offers) {
        return new TopUpService(f.loanRepository, f.instalmentRepository, f.applicationRepository, f.rulesRepository, f.applicationService, f.book,
                f.productCatalog, offers, mock(LoanRestructureRepository.class));
    }

    @Test
    void aRestructureNeedsTheBorrowerAndAnotherApproverAndKeepsTheOldScheduleAndRiskClass() {
        LoanFixture f = new LoanFixture();
        Loan loan = f.disbursed("1200000", 12);
        f.ageLoan(loan, 3);
        f.endOfDay.run(f.tenantId, LocalDate.now().minusDays(1), null);
        int dpdBefore = loan.getDpd();
        assertThat(dpdBefore).isPositive();
        BigDecimal principalBefore = sum(f.schedule(loan), LoanInstalment::principalOutstanding);
        BigDecimal interestOwed = f.schedule(loan).stream().filter(i -> !i.getDueDate().isAfter(LocalDate.now()))
                .map(LoanInstalment::interestOutstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<UUID, LoanRestructure> stored = new HashMap<>();
        List<LoanScheduleVersion> versions = new ArrayList<>();
        RestructureService service = restructures(f, stored, versions);
        RestructureService.Request r = new RestructureService.Request(RestructureType.TENURE_EXTENSION, "Drought: the harvest failed", UUID.randomUUID(),
                12, null, null, false, false);

        RestructureService.Simulation sim = service.simulate(loan.getId(), r, f.officer);
        assertThat(sim.newSchedule()).hasSize(12);
        assertThat(sim.newPrincipal()).isEqualByComparingTo(principalBefore);

        LoanRestructure x = service.request(loan.getId(), r, f.officer);
        assertThatThrownBy(() -> service.request(loan.getId(), r, f.officer)).hasMessageContaining("already in progress");
        assertThatThrownBy(() -> service.approve(x.getId(), null, f.analyst)).isInstanceOf(RuntimeException.class); // not accepted yet
        service.acceptOnPaper(x.getId(), UUID.randomUUID(), f.officer);
        assertThatThrownBy(() -> service.approve(x.getId(), null, f.officer)).hasMessage("You cannot approve a change you made");
        assertThatThrownBy(() -> service.approve(x.getId(), null, f.manager)).hasMessageContaining("original approver");
        f.postings.clear();
        service.approve(x.getId(), "Committee minute 3", f.analyst);

        assertThat(x.getStatus()).isEqualTo(LoanRestructure.Status.APPLIED);
        assertThat(loan.getRestructured()).isTrue();
        assertThat(loan.getRestructureCount()).isEqualTo(1);
        assertThat(loan.getClassificationFloorDpd()).as("the risk class holds until cured").isEqualTo(dpdBefore);
        assertThat(versions).as("the replaced schedule is kept").isNotEmpty();
        List<LoanInstalment> unpaid = f.schedule(loan).stream().filter(i -> i.totalOutstanding().signum() > 0).toList();
        assertThat(unpaid).hasSize(12);
        assertThat(unpaid).allSatisfy(i -> assertThat(i.getDueDate()).isAfter(LocalDate.now().minusDays(1)));
        assertThat(sum(unpaid, LoanInstalment::principalOutstanding)).isEqualByComparingTo(principalBefore);
        assertThat(sum(unpaid, LoanInstalment::interestOutstanding)).as("the overdue interest is carried, not lost").isGreaterThan(interestOwed);
        assertThat(f.balanced()).isTrue();
    }

    @Test
    void aPartlyPaidInstalmentStaysAsHistoryAndTheNewPlanIsNumberedAfterIt() {
        LoanFixture f = new LoanFixture();
        Loan loan = f.disbursed("1200000", 12);
        f.ageLoan(loan, 3);
        f.endOfDay.run(f.tenantId, LocalDate.now().minusDays(1), null);
        f.loanService.repay(loan.getId(), new RepaymentRequest(new BigDecimal("30000"), Channel.BANK, "PART-1", null), null, f.officer);
        RestructureService service = restructures(f, new HashMap<>(), new ArrayList<>());
        RestructureService.Request r = new RestructureService.Request(RestructureType.TENURE_EXTENSION, "Illness", null, 12, null, null, false, true);
        assertThat(service.simulate(loan.getId(), r, f.officer).newSchedule().get(0).number()).isEqualTo(2);
        LoanRestructure x = service.request(loan.getId(), r, f.officer);
        service.acceptOnPaper(x.getId(), UUID.randomUUID(), f.officer);
        service.approve(x.getId(), null, f.analyst);

        List<LoanInstalment> rows = f.schedule(loan);
        assertThat(rows).extracting(LoanInstalment::getNumber).doesNotHaveDuplicates().startsWith(1, 2);
        LoanInstalment kept = rows.get(0);
        assertThat(kept.totalOutstanding()).as("the paid part stays as history").isZero();
        assertThat(kept.getPrincipalPaid().add(kept.getInterestPaid()).add(kept.getPenaltyPaid())).isEqualByComparingTo("30000");
        assertThat(rows).hasSize(13);
        assertThat(f.balanced()).isTrue();
    }

    @Test
    void aTopUpPaysOffTheOldLoanAtDisbursementAndPaysOutOnlyTheRest() {
        LoanFixture f = new LoanFixture();
        Loan old = f.disbursed("1000000", 12);
        f.ageLoan(old, 7);
        for (LoanInstalment i : f.schedule(old).subList(0, 7)) {
            f.loanService.repay(old.getId(), new RepaymentRequest(i.totalOutstanding(), Channel.BANK, "PAY-" + i.getNumber(), null), null, f.officer);
            i.setPaidOn(i.getDueDate()); // paid on time
        }
        TopUpService topUps = topUps(f, mock(tz.com.microfinace.loans.repositories.TopUpOfferRepository.class));
        TopUpService.Eligibility e = topUps.eligibility(old.getId(), f.officer);
        assertThat(e.eligible()).as(e.reasons().toString()).isTrue();
        assertThat(e.repaidPercent()).isGreaterThan(new BigDecimal("50"));

        UUID id = topUps.create(old.getId(), f.request("2000000", 12), f.officer).getId();
        assertThat(f.applications.get(id).getRefinancesLoanId()).isEqualTo(old.getId());
        assertThatThrownBy(() -> topUps.create(old.getId(), f.request("2000000", 12), f.officer)).hasMessageContaining("already open");
        f.applicationService.submit(id, f.officer);
        f.applicationService.recommend(id, new RecommendationRequest(true, "Repaid well"), f.analyst);
        f.applicationService.approve(id, null, f.manager);
        f.applicationService.accept(id, f.officer);
        f.applicationService.requestDisbursement(id, new DisbursementRequest(Channel.BANK, "TRF-2"), f.operations);
        f.postings.clear();
        Loan fresh = f.loans.get(f.applicationService.authoriseDisbursement(id, f.manager).getId());

        assertThat(old.getStatus()).isEqualTo(LoanStatus.CLOSED);
        assertThat(old.getCloseReason()).isEqualTo(CloseReason.REFINANCED);
        PostingService.Posting paidOut = f.postings.stream().filter(p -> p.eventType().equals("LOAN_DISBURSED")).findFirst().orElseThrow();
        assertThat(paidOut.lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("2460");
            assertThat(l.credit()).isEqualByComparingTo(e.payoffToday());
        });
        PostingService.Posting settled = f.postings.stream().filter(p -> p.eventType().equals("LOAN_EARLY_SETTLED")).findFirst().orElseThrow();
        assertThat(settled.lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("2460");
            assertThat(l.debit()).isEqualByComparingTo(e.payoffToday());
        });
        assertThat(fresh.getPrincipal()).isEqualByComparingTo("2000000");
        CoolingOffService.Quote cq = new CoolingOffService(f.loanRepository, f.instalmentRepository, f.transactionRepository, f.applicationRepository, f.book,
                f.productCatalog, f.eventPublisher).quote(fresh.getId(), f.officer);
        assertThat(cq.refinancePayoff()).isEqualByComparingTo(e.payoffToday());
        assertThat(cq.note()).contains(old.getLoanNo()).contains("stays settled");
        assertThat(f.balanced()).isTrue();
        verify(f.glAccounts).ensureDefaultAccount(f.tenantId, "2460", f.manager.userId());
    }

    @Test
    void aLoanRepaidLateOrBarelyStartedCannotBeToppedUp() {
        LoanFixture f = new LoanFixture();
        Loan loan = f.disbursed("1000000", 12);
        TopUpService topUps = topUps(f, mock(tz.com.microfinace.loans.repositories.TopUpOfferRepository.class));
        assertThat(topUps.eligibility(loan.getId(), f.officer).reasons()).anySatisfy(r -> assertThat(r).contains("of the principal is repaid"));

        f.ageLoan(loan, 7);
        for (LoanInstalment i : f.schedule(loan).subList(0, 7)) {
            f.loanService.repay(loan.getId(), new RepaymentRequest(i.totalOutstanding(), Channel.BANK, "PAY-" + i.getNumber(), null), null, f.officer);
            i.setPaidOn(i.getDueDate().plusDays(i.getNumber() == 4 ? 20 : 0));
        }
        assertThat(topUps.eligibility(loan.getId(), f.officer).reasons()).singleElement().satisfies(r -> assertThat(r).contains("paid 20 days late"));
        assertThatThrownBy(() -> topUps.create(loan.getId(), f.request("2000000", 12), f.officer)).hasMessageContaining("cannot be topped up");
    }

    @Test
    void withinCoolingOffTheBorrowerReturnsPrincipalAndDaysInterestAndGetsTheFeesBack() {
        LoanFixture f = new LoanFixture();
        f.rules.setCoolingOffDays(14);
        Loan loan = f.disbursed("1000000", 12);
        assertThat(loan.getCoolingOffUntil()).isEqualTo(LocalDate.now().plusDays(14));
        CoolingOffService service = new CoolingOffService(f.loanRepository, f.instalmentRepository, f.transactionRepository, f.applicationRepository,
                f.book, f.productCatalog, f.eventPublisher);

        CoolingOffService.Quote q = service.quote(loan.getId(), f.officer);
        assertThat(q.open()).isTrue();
        assertThat(q.feesRefunded()).as("the 2% processing fee, without its tax").isEqualByComparingTo("20000");
        BigDecimal dayInterest = LoanBook.round(new BigDecimal("1000000").multiply(loan.getRate()).divide(new BigDecimal("36500"), java.math.MathContext.DECIMAL64), "TZS");
        assertThat(q.interest()).isEqualByComparingTo(dayInterest);
        assertThat(q.total()).isEqualByComparingTo(new BigDecimal("980000").add(dayInterest));
        assertThatThrownBy(() -> service.cancel(loan.getId(), new RepaymentRequest(q.total().add(BigDecimal.ONE), Channel.BANK, "RET-1", null), f.officer))
                .hasMessageContaining("returns " + q.total().toPlainString());
        f.postings.clear();
        service.cancel(loan.getId(), new RepaymentRequest(q.total(), Channel.BANK, "RET-1", null), f.officer);

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.CLOSED);
        assertThat(loan.getCloseReason()).isEqualTo(CloseReason.CANCELLED_COOLING_OFF);
        PostingService.Posting j = f.postings.stream().filter(p -> p.eventType().equals("LOAN_CANCELLED_COOLING_OFF")).findFirst().orElseThrow();
        assertThat(j.lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("4200");
            assertThat(l.debit()).isEqualByComparingTo("20000");
        }).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("1210");
            assertThat(l.credit()).isEqualByComparingTo("1000000");
        });
        assertThat(f.balanced()).isTrue();
        assertThat(f.schedule(loan)).allSatisfy(i -> assertThat(i.totalOutstanding()).isZero());
    }

    @Test
    void coolingOffEndsWithAPaymentOrWhenThePeriodIsOver() {
        LoanFixture f = new LoanFixture();
        CoolingOffService service = new CoolingOffService(f.loanRepository, f.instalmentRepository, f.transactionRepository, f.applicationRepository,
                f.book, f.productCatalog, f.eventPublisher);
        Loan none = f.disbursed("1000000", 12);
        assertThat(service.quote(none.getId(), f.officer).refusal()).contains("no cooling-off period");
        f.rules.setCoolingOffDays(14);
        Loan paid = f.disbursed("1000000", 12);
        f.loanService.repay(paid.getId(), new RepaymentRequest(new BigDecimal("10000"), Channel.BANK, "P-1", null), null, f.officer);
        assertThat(service.quote(paid.getId(), f.officer).refusal()).contains("Payments were made");
        Loan late = f.disbursed("1000000", 12);
        late.setCoolingOffUntil(LocalDate.now().minusDays(1));
        assertThatThrownBy(() -> service.cancel(late.getId(), new RepaymentRequest(BigDecimal.TEN, Channel.BANK, "R", null), f.officer))
                .hasMessageContaining("period ended");
    }

    @Test
    void anApprovedSettlementOfferLowersThePayoffAndWritesTheDiscountOff() {
        LoanFixture f = new LoanFixture();
        Loan loan = f.disbursed("1000000", 12);
        f.ageLoan(loan, 2);
        f.endOfDay.run(f.tenantId, LocalDate.now().minusDays(1), null);
        SettlementOfferService offers = new SettlementOfferService(f.offerRepository, f.loanRepository, f.instalmentRepository, f.book, f.productCatalog);
        PayoffQuote before = f.loanService.payoffQuote(loan.getId(), f.officer);
        assertThat(before.getPenalties()).isPositive();
        BigDecimal discount = before.getPenalties().add(before.getInterest()); // everything but principal, fees and the settlement fee

        assertThatThrownBy(() -> offers.propose(loan.getId(), new SettlementOfferService.OfferRequest(before.getPenalties().add(before.getInterest()).add(BigDecimal.ONE),
                LocalDate.now().plusDays(7), "Hardship"), f.officer)).hasMessageContaining("principal is not discounted");
        SettlementOffer o = offers.propose(loan.getId(), new SettlementOfferService.OfferRequest(discount, LocalDate.now().plusDays(7), "Hardship"), f.officer);
        assertThat(f.loanService.payoffQuote(loan.getId(), f.officer).getTotal()).as("only once approved").isEqualByComparingTo(before.getTotal());
        assertThatThrownBy(() -> offers.decide(o.getId(), true, f.officer)).hasMessage("You cannot approve a change you made");
        offers.decide(o.getId(), true, f.manager);

        PayoffQuote q = f.loanService.payoffQuote(loan.getId(), f.officer);
        assertThat(q.getDiscount()).isEqualByComparingTo(discount);
        assertThat(q.getTotal()).isEqualByComparingTo(before.getTotal().subtract(discount));
        BigDecimal accrued = sum(f.schedule(loan), LoanInstalment::getInterestRecognised).subtract(sum(f.schedule(loan), LoanInstalment::getInterestPaid))
                .max(BigDecimal.ZERO);
        assertThat(accrued).isPositive();
        f.postings.clear();
        f.loanService.settle(loan.getId(), new RepaymentRequest(q.getTotal(), Channel.BANK, "SET-1", null), null, f.officer);

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.CLOSED);
        assertThat(o.getStatus()).isEqualTo(SettlementOffer.Status.USED);
        PostingService.Posting w = f.postings.stream().filter(p -> p.eventType().equals("LOAN_SETTLEMENT_DISCOUNT")).findFirst().orElseThrow();
        assertThat(w.lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("1220");
            assertThat(l.credit()).as("the accrued interest discounted comes off the receivable").isEqualByComparingTo(accrued);
        });
        assertThat(f.balanced()).isTrue();
        assertThat(f.schedule(loan)).allSatisfy(i -> assertThat(i.totalOutstanding()).isZero());
    }

    @Test
    void theAddendumIsTheSameDocumentEachTimeAndAPaperAcceptanceNeedsTheUploadedScan() throws Exception {
        LoanFixture f = new LoanFixture();
        Loan loan = f.disbursed("1200000", 12);
        f.ageLoan(loan, 3);
        f.endOfDay.run(f.tenantId, LocalDate.now().minusDays(1), null);
        RestructureService service = restructures(f, new HashMap<>(), new ArrayList<>());
        LoanRestructure x = service.request(loan.getId(), new RestructureService.Request(RestructureType.TENURE_EXTENSION, "Illness", null, 12, null, null, false, false),
                f.officer);
        byte[] pdf = service.addendum(x.getId(), f.officer);
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        assertThat(x.getAddendumSha256()).isEqualTo(tz.com.microfinace.documentGeneration.services.LoanOfferService.sha256(pdf))
                .isEqualTo(tz.com.microfinace.documentGeneration.services.LoanOfferService.sha256(service.addendum(x.getId(), f.officer)));
        UUID missing = UUID.randomUUID();
        when(f.fileService.getFileById(eq(missing.toString()), any())).thenReturn(null);
        assertThatThrownBy(() -> service.acceptOnPaper(x.getId(), missing, f.officer)).hasMessageContaining("is not among the uploaded files");
        assertThat(service.acceptOnPaper(x.getId(), UUID.randomUUID(), f.officer).getStatus()).isEqualTo(LoanRestructure.Status.PENDING_APPROVAL);
    }

    @Test
    void aBulkMoratoriumPausesThePerformingLoansOfTheBatchWithoutCountingAsRestructures() {
        LoanFixture f = new LoanFixture();
        Loan late = f.disbursed("1000000", 12);
        f.ageLoan(late, 3);
        Loan a = f.disbursed("800000", 12), b = f.disbursed("600000", 6);
        f.endOfDay.run(f.tenantId, LocalDate.now().minusDays(1), null);
        assertThat(late.getDpd()).isGreaterThan(30);
        LocalDate firstDueBefore = f.schedule(a).get(0).getDueDate();
        RestructureService restructures = restructures(f, new HashMap<>(), new ArrayList<>());
        tz.com.microfinace.loans.repositories.MoratoriumBatchRepository repo = mock(tz.com.microfinace.loans.repositories.MoratoriumBatchRepository.class);
        Map<UUID, MoratoriumBatch> stored = new HashMap<>();
        when(repo.save(any())).thenAnswer(inv -> { MoratoriumBatch m = inv.getArgument(0); if (m.getId() == null) m.setId(UUID.randomUUID()); stored.put(m.getId(), m); return m; });
        when(repo.findByIdAndTenantId(any(), eq(f.tenantId))).thenAnswer(inv -> Optional.ofNullable(stored.get(inv.getArgument(0))));
        MoratoriumService service = new MoratoriumService(repo, f.loanRepository, f.instalmentRepository, restructures,
                mock(org.springframework.transaction.PlatformTransactionManager.class));

        assertThatThrownBy(() -> service.propose(new MoratoriumService.BatchRequest(RestructureType.TENURE_EXTENSION, 2, "Floods", null, true, null, null, 30), f.officer))
                .hasMessageContaining("MORATORIUM_FULL");
        MoratoriumBatch batch = service.propose(new MoratoriumService.BatchRequest(RestructureType.MORATORIUM_FULL, 2, "Floods in Kilosa; BoT circular 4/2026",
                null, true, List.of(f.branch), null, 30), f.officer);
        MoratoriumService.Preview p = service.preview(batch.getId(), f.officer);
        assertThat(p.sample()).extracting(MoratoriumService.Candidate::loanId).containsExactlyInAnyOrder(a.getId(), b.getId());
        assertThatThrownBy(() -> service.decide(batch.getId(), true, null, f.officer)).hasMessage("You cannot approve a change you made");
        f.postings.clear();
        MoratoriumBatch done = service.decide(batch.getId(), true, "Board resolution 7", f.manager);

        assertThat(done.getStatus()).isEqualTo(MoratoriumBatch.Status.APPLIED);
        assertThat(done.getLoansApplied()).isEqualTo(2);
        assertThat(done.getLoansSkipped()).isZero();
        LoanInstalment next = f.schedule(a).stream().filter(i -> i.totalOutstanding().signum() > 0).findFirst().orElseThrow();
        assertThat(next.getDueDate()).as("the first payment moves out by two periods").isAfterOrEqualTo(firstDueBefore.plusMonths(2).minusDays(3));
        assertThat(a.getRestructured()).as("declared relief is not a restructure").isNotEqualTo(Boolean.TRUE);
        assertThat(a.getClassificationFloorDpd()).isNull();
        assertThat(a.getScheduleVersion()).isEqualTo(2);
        assertThat(late.getScheduleVersion()).as("the loan already in arrears is left out").isNull();
        assertThat(f.balanced()).isTrue();
        verify(sms, atLeast(0)).send(any(), any());
    }

    @Test
    void aCampaignOffersTopUpsToEligibleLoansAndTheTopUpTakesTheOffer() {
        LoanFixture f = new LoanFixture();
        Loan good = f.disbursed("1000000", 12);
        f.ageLoan(good, 7);
        for (LoanInstalment i : f.schedule(good).subList(0, 7)) {
            f.loanService.repay(good.getId(), new RepaymentRequest(i.totalOutstanding(), Channel.BANK, "PAY-" + i.getNumber(), null), null, f.officer);
            i.setPaidOn(i.getDueDate());
        }
        f.disbursed("500000", 6); // barely started: not offered
        tz.com.microfinace.loans.repositories.TopUpOfferRepository offers = mock(tz.com.microfinace.loans.repositories.TopUpOfferRepository.class);
        List<TopUpOffer> saved = new ArrayList<>();
        when(offers.save(any())).thenAnswer(inv -> { TopUpOffer o = inv.getArgument(0); if (!saved.contains(o)) saved.add(o); return o; });
        when(offers.existsByTenantIdAndLoanIdAndStatusInAndExpiresOnGreaterThanEqual(any(), any(), any(), any())).thenAnswer(inv ->
                saved.stream().anyMatch(o -> o.getLoanId().equals(inv.getArgument(1)) && ((Collection<?>) inv.getArgument(2)).contains(o.getStatus())));
        when(offers.findFirstByTenantIdAndLoanIdAndStatusAndExpiresOnGreaterThanEqual(any(), any(), any(), any())).thenAnswer(inv ->
                saved.stream().filter(o -> o.getLoanId().equals(inv.getArgument(1)) && o.getStatus() == inv.getArgument(2)).findFirst());
        tz.com.microfinace.notification.services.Notifier notifier = mock(tz.com.microfinace.notification.services.Notifier.class);
        tz.com.microfinace.notification.entities.NotificationMessage queued = new tz.com.microfinace.notification.entities.NotificationMessage();
        queued.setStatus(tz.com.microfinace.notification.entities.MessageStatus.QUEUED);
        when(notifier.notify(any(), any(), eq(tz.com.microfinace.notification.entities.NotificationEvent.TOP_UP_OFFER), any(), any())).thenReturn(Optional.of(queued));
        TopUpService topUps = topUps(f, offers);
        TopUpCampaignService campaigns = new TopUpCampaignService(f.loanRepository, offers, topUps, notifier);

        TopUpCampaignService.Result r = campaigns.run(new TopUpCampaignService.CampaignRequest(new BigDecimal("150"), 30, null, null, false), f.officer);
        assertThat(r.loansChecked()).isEqualTo(2);
        assertThat(r.eligible()).isEqualTo(1);
        assertThat(r.sent()).isEqualTo(1);
        assertThat(r.offers()).singleElement().satisfies(o -> assertThat(o.getMaxAmount()).isEqualByComparingTo("1500000"));
        assertThat(campaigns.run(new TopUpCampaignService.CampaignRequest(null, null, null, null, false), f.officer).alreadyOffered())
                .as("one open offer per loan").isEqualTo(1);

        UUID app = topUps.create(good.getId(), f.request("1400000", 12), f.officer).getId();
        assertThat(saved.get(0).getStatus()).isEqualTo(TopUpOffer.Status.TAKEN);
        assertThat(saved.get(0).getApplicationId()).isEqualTo(app);
    }
}
