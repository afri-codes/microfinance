package tz.com.microfinace.cash.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.UserService;
import tz.com.microfinace.cash.dto.*;
import tz.com.microfinace.cash.entities.*;
import tz.com.microfinace.cash.repositories.*;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CashServicesTest {
    private final UUID tenantId = UUID.randomUUID();
    private final UUID mwanza = UUID.randomUUID(), arusha = UUID.randomUUID();
    private final AuthContext teller = ctx(), headTeller = ctx(), manager = ctx(), other = ctx();

    private final Map<UUID, Vault> vaults = new LinkedHashMap<>();
    private final Map<UUID, Till> tills = new LinkedHashMap<>();
    private final Map<UUID, TillSession> sessions = new LinkedHashMap<>();
    private final Map<UUID, CashMovement> movements = new LinkedHashMap<>();
    private final Map<UUID, CashCount> counts = new LinkedHashMap<>();
    private final List<PostingService.Posting> postings = new ArrayList<>();

    private final VaultRepository vaultRepository = mock(VaultRepository.class);
    private final TillRepository tillRepository = mock(TillRepository.class);
    private final TillSessionRepository sessionRepository = mock(TillSessionRepository.class);
    private final CashMovementRepository movementRepository = mock(CashMovementRepository.class);
    private final CashCountRepository countRepository = mock(CashCountRepository.class);
    private final CashSettingsRepository settingsRepository = mock(CashSettingsRepository.class);
    private final PostingService postingService = mock(PostingService.class);
    private final TenantService tenantService = mock(TenantService.class);

    private CashServiceImpl service;
    private TellerCashImpl tellerCash;
    private VaultCustodyService custody;
    private final Map<UUID, VaultDay> days = new LinkedHashMap<>();
    private final VaultDayRepository dayRepository = mock(VaultDayRepository.class);

    @BeforeEach
    void setUp() {
        CashBook book = new CashBook(settingsRepository, movementRepository, postingService);
        tellerCash = new TellerCashImpl(tillRepository, sessionRepository, movementRepository, book);
        CashDenominations denominations = new CashDenominations(mock(tz.com.microfinace.cash.repositories.CashDenominationRepository.class));
        custody = new VaultCustodyService(dayRepository, vaultRepository, tillRepository, sessionRepository, movementRepository, countRepository, book,
                denominations);
        service = new CashServiceImpl(settingsRepository, vaultRepository, tillRepository, sessionRepository, movementRepository, countRepository,
                book, tellerCash, mock(GlAccountDirectory.class), mock(OrgUnitDirectory.class), mock(UserService.class), tenantService, custody, denominations);
        when(countRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(counts.get(inv.getArgument(0))));
        when(countRepository.findByTenantIdAndInvestigationOrderByCreatedAt(eq(tenantId), any())).thenAnswer(inv -> counts.values().stream()
                .filter(c -> inv.getArgument(1).equals(c.getInvestigation())).toList());
        when(countRepository.existsByTillSessionIdAndInvestigation(any(), any())).thenAnswer(inv -> counts.values().stream()
                .anyMatch(c -> inv.getArgument(0).equals(c.getTillSessionId()) && inv.getArgument(1).equals(c.getInvestigation())));
        stubStore(dayRepository, days);
        when(dayRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(days.get(inv.getArgument(0))));
        when(dayRepository.findFirstByVaultIdAndStatusInOrderByBusinessDateDesc(any(), any())).thenAnswer(inv -> days.values().stream()
                .filter(d -> d.getVaultId().equals(inv.getArgument(0)) && ((Collection<?>) inv.getArgument(1)).contains(d.getStatus())).findFirst());
        when(dayRepository.existsByVaultIdAndBusinessDate(any(), any())).thenAnswer(inv -> days.values().stream()
                .anyMatch(d -> d.getVaultId().equals(inv.getArgument(0)) && d.getBusinessDate().equals(inv.getArgument(1))));
        when(tillRepository.findByTenantIdOrderByCode(eq(tenantId))).thenAnswer(inv -> List.copyOf(tills.values()));
        when(tenantService.getSettings(tenantId)).thenReturn(new TenantSettingsDto("TZS", null, null, null, null));
        when(settingsRepository.findByTenantId(any())).thenReturn(Optional.empty());
        when(postingService.post(any())).thenAnswer(inv -> {
            postings.add(inv.getArgument(0));
            JournalResponse j = new JournalResponse();
            j.setId(UUID.randomUUID());
            return j;
        });
        stubStore(vaultRepository, vaults);
        when(vaultRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(vaults.get(inv.getArgument(0))));
        when(vaultRepository.findByTenantIdAndBranchId(eq(tenantId), any())).thenAnswer(inv -> vaults.values().stream()
                .filter(v -> v.getBranchId().equals(inv.getArgument(1))).toList());
        when(vaultRepository.findByTenantIdAndBranchIdAndCurrency(eq(tenantId), any(), any())).thenReturn(Optional.empty());
        stubStore(tillRepository, tills);
        when(tillRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(tills.get(inv.getArgument(0))));
        when(tillRepository.existsByTenantIdAndStatus(eq(tenantId), any())).thenAnswer(inv -> tills.values().stream().anyMatch(t -> t.getStatus() == inv.getArgument(1)));
        when(tillRepository.findByTenantIdAndTellerUserIdAndStatus(eq(tenantId), any(), any())).thenAnswer(inv -> tills.values().stream()
                .filter(t -> t.getTellerUserId().equals(inv.getArgument(1)) && t.getStatus() == inv.getArgument(2)).toList());
        when(tillRepository.existsByTenantIdAndBranchIdAndStatus(eq(tenantId), any(), any())).thenAnswer(inv -> tills.values().stream()
                .anyMatch(t -> t.getBranchId().equals(inv.getArgument(1)) && t.getStatus() == inv.getArgument(2)));
        stubStore(sessionRepository, sessions);
        when(sessionRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(sessions.get(inv.getArgument(0))));
        when(sessionRepository.findByTillIdAndStatusIn(any(), any())).thenAnswer(inv -> {
            Collection<SessionStatus> statuses = inv.getArgument(1);
            return sessions.values().stream().filter(s -> s.getTillId().equals(inv.getArgument(0)) && statuses.contains(s.getStatus())).toList();
        });
        when(sessionRepository.findByTenantIdAndTellerUserIdAndStatus(eq(tenantId), any(), any())).thenAnswer(inv -> sessions.values().stream()
                .filter(s -> s.getTellerUserId().equals(inv.getArgument(1)) && s.getStatus() == inv.getArgument(2)).toList());
        when(sessionRepository.findByTenantIdAndStatusInOrderByBusinessDate(eq(tenantId), any())).thenAnswer(inv -> {
            Collection<SessionStatus> statuses = inv.getArgument(1);
            return sessions.values().stream().filter(s -> statuses.contains(s.getStatus())).toList();
        });
        stubStore(movementRepository, movements);
        when(movementRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(movements.get(inv.getArgument(0))));
        when(movementRepository.findByTillSessionIdOrderByCreatedAt(any())).thenAnswer(inv -> movements.values().stream()
                .filter(m -> inv.getArgument(0).equals(m.getTillSessionId())).toList());
        when(movementRepository.findByTenantIdAndReference(eq(tenantId), any())).thenAnswer(inv -> movements.values().stream()
                .filter(m -> inv.getArgument(1).equals(m.getReference())).toList());
        when(movementRepository.findByTenantIdAndStatusInOrderByCreatedAt(eq(tenantId), any())).thenAnswer(inv -> {
            Collection<MovementStatus> statuses = inv.getArgument(1);
            return movements.values().stream().filter(m -> statuses.contains(m.getStatus())).toList();
        });
        stubStore(countRepository, counts);
    }

    @Test
    void vaultMovementsNeedASecondPersonAndPostToTheLedger() {
        VaultResponse vault = vault(mwanza, "MWZ-V");
        MovementResponse fromBank = service.requestBankMovement(vault.getId(), false, new AmountRequest(new BigDecimal("5000000"), "CHQ-1", null), headTeller);

        assertThatThrownBy(() -> service.confirmMovement(fromBank.getId(), headTeller)).hasMessageContaining("needs a second person");
        service.confirmMovement(fromBank.getId(), manager);

        assertThat(vaults.get(vault.getId()).getBalance()).isEqualByComparingTo("5000000");
        assertThat(postings).singleElement().satisfies(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly("1110", "1130"));
        assertThatThrownBy(() -> service.requestBankMovement(vault.getId(), true, new AmountRequest(new BigDecimal("9000000"), null, null), headTeller))
                .hasMessageContaining("The vault holds 5000000");
    }

    @Test
    void aTellersDayFloatCustomerCashCountAndCloseWithAShortage() {
        UUID sessionId = openTillWithFloat("1000000");

        // customer cash through the till (what savings does)
        TellerCash.TillUse use = tellerCash.prepare(tenantId, teller.userId(), true, new BigDecimal("200000"), "TZS").orElseThrow();
        assertThat(use.accountCode()).isEqualTo("1120");
        tellerCash.record(tenantId, use, true, new BigDecimal("200000"), "SAV-1", "Deposit", teller.userId());
        assertThatThrownBy(() -> tellerCash.prepare(tenantId, teller.userId(), false, new BigDecimal("2000000"), "TZS"))
                .hasMessageContaining("Not enough cash in your till: 1200000");
        tellerCash.record(tenantId, tellerCash.prepare(tenantId, teller.userId(), false, new BigDecimal("50000"), "TZS").orElseThrow(), false,
                new BigDecimal("50000"), "SAV-2", "Withdrawal", teller.userId());
        assertThat(service.getSession(sessionId, teller).getExpectedBalance()).isEqualByComparingTo("1150000");

        // counted 10,000 short
        service.submitCount(sessionId, count("10000", 114, "1000", 0), teller);
        assertThat(sessions.get(sessionId).getVariance()).isEqualByComparingTo("-10000");
        assertThatThrownBy(() -> tellerCash.prepare(tenantId, teller.userId(), true, BigDecimal.ONE, "TZS")).hasMessageContaining("Open your till first");
        assertThatThrownBy(() -> service.approveClose(sessionId, "ok", teller)).hasMessageContaining("second person");
        assertThatThrownBy(() -> service.approveClose(sessionId, null, manager)).hasMessageContaining("Explain the shortage of 10000");

        SessionResponse closed = service.approveClose(sessionId, "Teller to repay", manager);

        assertThat(closed.getStatus()).isEqualTo(SessionStatus.CLOSED);
        assertThat(vaults.values().iterator().next().getBalance()).isEqualByComparingTo("5140000"); // 4,000,000 left + 1,140,000 counted back
        PostingService.Posting close = postings.get(postings.size() - 1);
        assertThat(close.lines()).extracting(PostingService.Line::accountCode).containsExactly("1310", "1120", "1110", "1120");
        assertThat(balanced()).isTrue();
    }

    @Test
    void pendingReturnsReserveCashAndTheTillLimitStopsCashIn() {
        UUID sessionId = openTillWithFloat("1000000");
        tills.values().iterator().next().setTillLimit(new BigDecimal("900000"));

        assertThatThrownBy(() -> tellerCash.prepare(tenantId, teller.userId(), true, BigDecimal.TEN, "TZS")).hasMessageContaining("return the excess");
        MovementResponse ret = service.returnCash(sessionId, new AmountRequest(new BigDecimal("300000"), null, null), teller);
        assertThatThrownBy(() -> tellerCash.prepare(tenantId, teller.userId(), false, new BigDecimal("800000"), "TZS"))
                .hasMessageContaining("700000 available");
        assertThatThrownBy(() -> service.submitCount(sessionId, count("1000", 1, "1000", 0), teller)).hasMessageContaining("waiting for confirmation");

        service.confirmMovement(ret.getId(), headTeller);
        assertThat(tellerCash.prepare(tenantId, teller.userId(), true, BigDecimal.TEN, "TZS")).isPresent();
    }

    @Test
    void customerCashIsGivenBackOnlyWhileTheSessionIsOpen() {
        UUID sessionId = openTillWithFloat("100000");
        TellerCash.TillUse use = tellerCash.prepare(tenantId, teller.userId(), true, new BigDecimal("40000"), "TZS").orElseThrow();
        tellerCash.record(tenantId, use, true, new BigDecimal("40000"), "SAV-9", "Deposit", teller.userId());

        tellerCash.reverse(tenantId, "SAV-9", manager.userId());
        assertThat(sessions.get(sessionId).expectedBalance()).isEqualByComparingTo("100000");

        tellerCash.record(tenantId, use, true, new BigDecimal("40000"), "SAV-10", "Deposit", teller.userId());
        service.submitCount(sessionId, count("10000", 14, "1000", 0), teller);
        assertThatThrownBy(() -> tellerCash.reverse(tenantId, "SAV-10", manager.userId())).hasMessageContaining("manual journal");
    }

    @Test
    void institutionsWithoutTillsKeepPostingToTheirCashAccount() {
        assertThat(tellerCash.prepare(tenantId, teller.userId(), true, BigDecimal.TEN, "TZS")).isEmpty();
    }

    @Test
    void transfersTravelThroughCashInTransitAndAreReceivedByAnotherPerson() {
        VaultResponse from = funded(vault(mwanza, "MWZ-V"), "3000000");
        VaultResponse to = vault(arusha, "ARU-V");
        MovementResponse t = service.requestTransfer(from.getId(), new TransferRequest(to.getId(), new BigDecimal("1000000"), "Float for Arusha"), headTeller);

        service.confirmMovement(t.getId(), manager);
        assertThat(movements.get(t.getId()).getStatus()).isEqualTo(MovementStatus.IN_TRANSIT);
        assertThat(vaults.get(from.getId()).getBalance()).isEqualByComparingTo("2000000");
        assertThatThrownBy(() -> service.receiveTransfer(t.getId(), manager)).hasMessageContaining("second person");

        service.receiveTransfer(t.getId(), other);

        assertThat(vaults.get(to.getId()).getBalance()).isEqualByComparingTo("1000000");
        PostingService.Posting sent = postings.get(postings.size() - 2), received = postings.get(postings.size() - 1);
        assertThat(sent.lines()).extracting(PostingService.Line::accountCode, PostingService.Line::orgUnitId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("1150", mwanza), org.assertj.core.groups.Tuple.tuple("1110", mwanza));
        assertThat(received.lines()).extracting(PostingService.Line::accountCode, PostingService.Line::orgUnitId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("1110", arusha), org.assertj.core.groups.Tuple.tuple("1150", arusha));
    }

    @Test
    void openTillsHoldBackMonthEndAndCashHoldsBackBranchClosure() {
        UUID sessionId = openTillWithFloat("100000");
        sessions.get(sessionId).setBusinessDate(LocalDate.now().minusMonths(1));
        CashPeriodCloseCheck periodCheck = new CashPeriodCloseCheck(sessionRepository, movementRepository);
        CashBranchClosureCheck branchCheck = new CashBranchClosureCheck(vaultRepository, tillRepository);

        assertThat(periodCheck.blockingReason(tenantId, YearMonth.now().minusMonths(1))).hasValue("1 till session(s) are not closed");
        assertThat(branchCheck.blockingReason(tenantId, mwanza)).get().asString().contains("its vault holds");
        assertThat(branchCheck.blockingReason(tenantId, arusha)).isEmpty();
    }

    @Test
    void onlyTheTellerOpensTheirTillOnceAndSurpriseCountsAreBySomeoneElse() {
        VaultResponse vault = vault(mwanza, "MWZ-V");
        TillResponse till = service.createTill(new TillRequest(vault.getId(), "T1", "Counter 1", teller.userId(), null, null), manager);

        assertThatThrownBy(() -> service.openSession(till.getId(), manager)).hasMessageContaining("Only the till's teller");
        SessionResponse s = service.openSession(till.getId(), teller);
        assertThatThrownBy(() -> service.openSession(till.getId(), teller)).hasMessageContaining("not closed");
        assertThatThrownBy(() -> service.surpriseCount(s.getId(), count("1000", 0, "1000", 0), teller)).hasMessageContaining("second person");
        assertThat(service.surpriseCount(s.getId(), count("1000", 1, "1000", 0), manager).getVariance()).isEqualByComparingTo("1000");
    }

    // ---------------------------------------------------------------- helpers

    @Test
    void underDualCustodyTwoCustodiansOpenAndCloseTheVaultAndCashMovesOnlyWhileItIsOpen() {
        VaultResponse v = funded(service.createVault(new VaultRequest(mwanza, "MWZ-V", "Mwanza vault", null, new BigDecimal("3000000")), manager), "5000000");
        when(settingsRepository.findByTenantId(any())).thenReturn(Optional.of(new CashSettings(tenantId, "1110", "1120", "1130", "1150", "1310", "2430", true)));
        MovementResponse banked = service.requestBankMovement(v.getId(), true, new AmountRequest(new BigDecimal("1000000"), "DEP-1", null), headTeller);
        assertThatThrownBy(() -> service.confirmMovement(banked.getId(), manager)).hasMessageContaining("is not open: two custodians open it first");

        CountRequest c = count("10000", 499, "1000", 0); // 4,990,000: 10,000 short of the books
        VaultDay d = custody.open(v.getId(), new VaultCustodyService.VaultCount(c.getLines(), null, null), headTeller);
        assertThatThrownBy(() -> custody.confirmOpen(d.getId(), new VaultCustodyService.VaultCount(c.getLines(), null, null), headTeller))
                .hasMessageContaining("needs a second person");
        assertThatThrownBy(() -> custody.confirmOpen(d.getId(), new VaultCustodyService.VaultCount(count("10000", 500, "1000", 0).getLines(), null, null), manager))
                .hasMessageContaining("The two counts differ");
        assertThatThrownBy(() -> custody.confirmOpen(d.getId(), new VaultCustodyService.VaultCount(c.getLines(), null, null), manager))
                .hasMessageContaining("explain the shortage");
        postings.clear();
        custody.confirmOpen(d.getId(), new VaultCustodyService.VaultCount(c.getLines(), "Miscount at yesterday's close; under investigation", null), manager);
        assertThat(d.getStatus()).isEqualTo(VaultDay.Status.OPEN);
        assertThat(d.getOpenVariance()).isEqualByComparingTo("-10000");
        assertThat(vaults.get(v.getId()).getBalance()).isEqualByComparingTo("4990000");
        assertThat(postings).singleElement().satisfies(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly("1310", "1110"));

        service.confirmMovement(banked.getId(), manager); // now open: 3,990,000 left
        TillResponse till = service.createTill(new TillRequest(v.getId(), "T1", "Counter 1", teller.userId(), null, null), manager);
        SessionResponse session = service.openSession(till.getId(), teller);
        assertThatThrownBy(() -> custody.close(d.getId(), new VaultCustodyService.VaultCount(c.getLines(), null, null), headTeller)).hasMessageContaining("Close the tills first: T1");
        service.submitCount(session.getId(), count("10000", 0, "1000", 0), teller);
        service.approveClose(session.getId(), null, manager);

        List<CountLine> closing = count("10000", 399, "1000", 0).getLines(); // 3,990,000, above the 3,000,000 insurance limit
        custody.close(d.getId(), new VaultCustodyService.VaultCount(closing, null, null), headTeller);
        assertThatThrownBy(() -> custody.confirmClose(d.getId(), new VaultCustodyService.VaultCount(closing, null, null), manager))
                .hasMessageContaining("above its insurance limit of 3000000");
        custody.confirmClose(d.getId(), new VaultCustodyService.VaultCount(closing, null, "Bank closed for the public holiday; CIT booked for 08:00"), manager);
        assertThat(d.getStatus()).isEqualTo(VaultDay.Status.CLOSED);
        assertThat(d.getInsuranceException()).contains("public holiday");
        assertThatThrownBy(() -> custody.open(v.getId(), new VaultCustodyService.VaultCount(closing, null, null), headTeller)).hasMessageContaining("already opened and closed today");
        assertThat(balanced()).isTrue();
    }

    @Test
    void aTellerHoldsATillPerCurrencyAndLimitsApplyWithinTheCurrency() {
        VaultResponse tzs = funded(vault(mwanza, "MWZ-V"), "5000000");
        VaultResponse usd = funded(service.createVault(new VaultRequest(mwanza, "MWZ-USD", "Mwanza USD vault", "USD", null), manager), "20000");
        TillResponse t1 = service.createTill(new TillRequest(tzs.getId(), "T1", "Counter 1", teller.userId(), null, new BigDecimal("2000000")), manager);
        assertThatThrownBy(() -> service.createTill(new TillRequest(tzs.getId(), "T1B", "Counter 1b", teller.userId(), null, null), manager))
                .hasMessageContaining("already has an active TZS till");
        TillResponse t2 = service.createTill(new TillRequest(usd.getId(), "T1-USD", "Counter 1 USD", teller.userId(), null, new BigDecimal("1000")), manager);
        SessionResponse s1 = service.openSession(t1.getId(), teller);
        assertThatThrownBy(() -> tellerCash.prepare(tenantId, teller.userId(), true, new BigDecimal("100"), "USD")).hasMessageContaining("Open your USD till first");
        SessionResponse s2 = service.openSession(t2.getId(), teller);
        TellerCash.TillUse use = tellerCash.prepare(tenantId, teller.userId(), true, new BigDecimal("500"), "USD").orElseThrow();
        assertThat(use.sessionId()).isEqualTo(s2.getId());
        assertThat(tellerCash.prepare(tenantId, teller.userId(), true, new BigDecimal("500"), "TZS").orElseThrow().sessionId()).isEqualTo(s1.getId());
        assertThat(tellerCash.aboveTransactionLimit(tenantId, teller.userId(), new BigDecimal("1500"), "USD")).isTrue();
        assertThat(tellerCash.aboveTransactionLimit(tenantId, teller.userId(), new BigDecimal("1500"), "TZS")).as("1,500 TZS is under the TZS limit").isFalse();
        CashPosition pos = service.position(mwanza, manager);
        assertThat(pos.getCurrency()).isEqualTo("TZS");
        assertThat(pos.getVaultCash()).as("USD is not added to TZS").isEqualByComparingTo("5000000");
        assertThat(pos.getByCurrency()).extracting(CashPosition.Totals::currency, t -> t.vaultCash().stripTrailingZeros())
                .containsExactly(org.assertj.core.groups.Tuple.tuple("TZS", new BigDecimal("5E+6")), org.assertj.core.groups.Tuple.tuple("USD", new BigDecimal("2E+4")));
    }

    @Test
    void countsUseRealNotesAndASurpriseShortfallIsInvestigatedBeforeTheTillCloses() {
        UUID sessionId = openTillWithFloat("100000");
        assertThatThrownBy(() -> service.submitCount(sessionId, count("3000", 10, "1000", 70), teller)).hasMessageContaining("3000 is not a TZS note or coin");
        CountResponse surprise = service.surpriseCount(sessionId, count("10000", 9, "1000", 0), headTeller); // 90,000 of 100,000
        assertThat(surprise.getInvestigation()).isEqualTo("OPEN");
        assertThat(service.investigations(manager)).extracting(CountResponse::getId).containsExactly(surprise.getId());
        service.submitCount(sessionId, count("10000", 10, "1000", 0), teller);
        assertThatThrownBy(() -> service.approveClose(sessionId, null, manager)).hasMessageContaining("record the finding of the investigation first");
        assertThatThrownBy(() -> service.resolveInvestigation(surprise.getId(), "Found", headTeller)).hasMessageContaining("needs a second person");
        CountResponse done = service.resolveInvestigation(surprise.getId(), "A 10,000 note was in the cash drawer tray, not miscounted", manager);
        assertThat(done.getInvestigation()).isEqualTo("RESOLVED");
        assertThat(service.approveClose(sessionId, null, manager).getStatus()).isEqualTo(SessionStatus.CLOSED);
    }

    private UUID openTillWithFloat(String amount) {
        VaultResponse vault = funded(vault(mwanza, "MWZ-V"), "5000000");
        TillResponse till = service.createTill(new TillRequest(vault.getId(), "T1", "Counter 1", teller.userId(), null, null), manager);
        SessionResponse session = service.openSession(till.getId(), teller);
        MovementResponse f = service.requestFloat(session.getId(), new AmountRequest(new BigDecimal(amount), null, null), teller);
        assertThatThrownBy(() -> service.confirmMovement(f.getId(), teller)).hasMessageContaining("second person");
        service.confirmMovement(f.getId(), headTeller);
        return session.getId();
    }

    private VaultResponse vault(UUID branch, String code) {
        return service.createVault(new VaultRequest(branch, code, code + " vault", null, null), manager);
    }

    private VaultResponse funded(VaultResponse vault, String amount) {
        MovementResponse m = service.requestBankMovement(vault.getId(), false, new AmountRequest(new BigDecimal(amount), null, null), headTeller);
        service.confirmMovement(m.getId(), manager);
        return vault;
    }

    private static CountRequest count(String denomination, int pieces, String coin, int coins) {
        return new CountRequest(List.of(new CountLine(new BigDecimal(denomination), pieces), new CountLine(new BigDecimal(coin), coins)), null);
    }

    private boolean balanced() {
        return postings.stream().allMatch(p -> p.lines().stream().map(l -> Optional.ofNullable(l.debit()).orElse(BigDecimal.ZERO)
                .subtract(Optional.ofNullable(l.credit()).orElse(BigDecimal.ZERO))).reduce(BigDecimal.ZERO, BigDecimal::add).signum() == 0);
    }

    private AuthContext ctx() {
        return new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    }

    @SuppressWarnings("unchecked")
    private static <T extends BaseEntity<UUID>> void stubStore(org.springframework.data.jpa.repository.JpaRepository<T, UUID> repo, Map<UUID, T> map) {
        when(repo.save(any())).thenAnswer(inv -> {
            T e = inv.getArgument(0);
            if (e.getId() == null) e.setId(UUID.randomUUID());
            if (e.getCreatedAt() == null) e.setCreatedAt(java.time.LocalDateTime.now());
            map.put(e.getId(), e);
            return e;
        });
        when(repo.findById(any())).thenAnswer(inv -> Optional.ofNullable(map.get(inv.getArgument(0))));
    }
}
