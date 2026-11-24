package tz.com.microfinace.fraud.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.fraud.entities.*;
import tz.com.microfinace.fraud.repositories.*;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FraudTest {
    private final UUID tenantId = UUID.randomUUID(), officer = UUID.randomUUID(), customerId = UUID.randomUUID(), applicationId = UUID.randomUUID();
    private final AuthContext risk = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"), head = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, FraudAlert> alertStore = new LinkedHashMap<>();
    private final Map<UUID, FraudCase> caseStore = new LinkedHashMap<>();
    private final List<FraudEvidence> evidence = new ArrayList<>();
    private final List<FraudAction> actions = new ArrayList<>();
    private final Map<UUID, BlacklistEntry> listed = new LinkedHashMap<>();
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final EntityManager em = mock(EntityManager.class);
    private FraudAlerts alerts;
    private FraudCases cases;
    private Blacklist blacklist;
    private FraudGate gate;
    private long sharedPhone, devices, visits;
    private Customer customer;

    @BeforeEach
    void setUp() {
        FraudAlertRepository ar = mock(FraudAlertRepository.class);
        when(ar.save(any())).thenAnswer(inv -> put(alertStore, inv.getArgument(0)));
        when(ar.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(alertStore.get(inv.getArgument(0))));
        when(ar.findByTenantIdAndDedupeKey(eq(tenantId), any())).thenAnswer(inv -> alertStore.values().stream().filter(a -> a.getDedupeKey().equals(inv.getArgument(1))).findFirst());
        when(ar.findByCaseIdOrderByCreatedAt(any())).thenAnswer(inv -> alertStore.values().stream().filter(a -> inv.getArgument(0).equals(a.getCaseId())).toList());
        when(ar.findByTenantIdOrderByCreatedAtDesc(tenantId)).thenAnswer(inv -> new ArrayList<>(alertStore.values()));
        FraudCaseRepository cr = mock(FraudCaseRepository.class);
        when(cr.save(any())).thenAnswer(inv -> put(caseStore, inv.getArgument(0)));
        when(cr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(caseStore.get(inv.getArgument(0))));
        when(cr.findByTenantIdAndStatusIn(eq(tenantId), any())).thenAnswer(inv -> caseStore.values().stream()
                .filter(c -> ((Collection<?>) inv.getArgument(1)).contains(c.getStatus())).toList());
        when(cr.findByTenantIdOrderByCreatedAtDesc(tenantId)).thenAnswer(inv -> new ArrayList<>(caseStore.values()));
        FraudEvidenceRepository er = mock(FraudEvidenceRepository.class);
        when(er.save(any())).thenAnswer(inv -> { evidence.add(inv.getArgument(0)); return inv.getArgument(0); });
        when(er.findByCaseIdOrderByCreatedAt(any())).thenAnswer(inv -> evidence.stream().filter(e -> e.getCaseId().equals(inv.getArgument(0))).toList());
        FraudActionRepository xr = mock(FraudActionRepository.class);
        when(xr.save(any())).thenAnswer(inv -> { actions.add(inv.getArgument(0)); return inv.getArgument(0); });
        when(xr.findByCaseIdOrderByCreatedAt(any())).thenAnswer(inv -> actions.stream().filter(e -> e.getCaseId().equals(inv.getArgument(0))).toList());
        BlacklistRepository br = mock(BlacklistRepository.class);
        when(br.save(any())).thenAnswer(inv -> put(listed, inv.getArgument(0)));
        when(br.findFirstByTenantIdAndKindAndValueIndexAndStatus(eq(tenantId), any(), any(), any())).thenAnswer(inv -> listed.values().stream()
                .filter(b -> b.getKind() == inv.getArgument(1) && b.getValueIndex().equals(inv.getArgument(2)) && b.getStatus() == inv.getArgument(3)).findFirst());
        when(br.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(listed.get(inv.getArgument(0))));

        alerts = new FraudAlerts(ar, cr, mock(FraudSettingsRepository.class), events);
        blacklist = new Blacklist(br, alerts, mock(TenantService.class));
        ReflectionTestUtils.setField(blacklist, "entityManager", em);
        cases = new FraudCases(cr, ar, er, xr, alerts, blacklist);
        ReflectionTestUtils.setField(cases, "entityManager", em);
        gate = new FraudGate(alerts, cases, blacklist);
        ReflectionTestUtils.setField(gate, "entityManager", em);

        customer = new Customer();
        customer.setId(customerId);
        customer.setTenantId(tenantId);
        customer.setCustomerNo("CU-1");
        customer.setDisplayName("Asha Juma");
        customer.setOfficerId(officer);
        customer.setPhone("+255712000001");
        customer.setIdNumber("19900101-12345-00001-21");
        TypedQuery<Customer> cq = query(Customer.class);
        when(cq.getResultStream()).thenAnswer(inv -> Stream.of(customer));
        when(em.createQuery(anyString(), eq(Customer.class))).thenReturn(cq);
        when(em.createQuery(anyString(), eq(Long.class))).thenAnswer(inv -> {
            String jpql = inv.getArgument(0);
            TypedQuery<Long> q = query(Long.class);
            when(q.getSingleResult()).thenReturn(jpql.contains("FieldDevice") ? devices : jpql.contains("FieldVisit") ? visits : sharedPhone);
            return q;
        });
    }

    @Test
    void linkedCustomersFormGroupsAndRepeatedSignalsAreOneAlert() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID(), d = UUID.randomUUID(), e = UUID.randomUUID();
        List<Set<UUID>> groups = FraudGraph.components(List.of(new FraudGraph.Edge(a, b, "SHARED_PHONE", "p"), new FraudGraph.Edge(b, c, "GUARANTOR", "g"),
                new FraudGraph.Edge(d, e, "SAME_PAYOUT_ACCOUNT", "x")));
        assertThat(groups).hasSize(2).anySatisfy(g -> assertThat(g).containsExactlyInAnyOrder(a, b, c)).anySatisfy(g -> assertThat(g).containsExactlyInAnyOrder(d, e));
        assertThat(Blacklist.mask("+255712345678")).isEqualTo("+255******678");

        FraudAlerts.Signal s = new FraudAlerts.Signal(tenantId, FraudAlert.Type.PAYMENT, "CALLBACK_SIGNATURE_INVALID", FraudAlert.Subject.PAYMENT, null, "rail", 60,
                "fake", Map.of(), "CALLBACK:rail:10h");
        alerts.raise(s);
        FraudAlert again = alerts.raise(s);
        assertThat(alertStore).hasSize(1);
        assertThat(again.getOccurrences()).isEqualTo(2);
        verify(events, times(1)).publishEvent(any(FraudAlerts.FraudAlertRaised.class));
        alerts.dismiss(again.getId(), new FraudAlerts.Triage("Scheme rotated its key; confirmed with TIPS"), risk);
        alerts.raise(s);
        assertThat(alertStore).as("a dismissed signal is not raised again in its window").hasSize(1);
        assertThat(((List<FraudAlerts.RuleStats>) alerts.stats(risk).get("rules")).get(0).falsePositiveRate()).isEqualTo(100.0);
    }

    @Test
    void insiderSignalsAtThePayoutAlertThenFreezeAndTheCaseHoldsLaterPayouts() {
        // the officer authorises a payout to their own customer: an alert, not yet a freeze
        assertThat(gate.check(tenantId, applicationId, "LA-1", customerId, officer, head.userId(), officer, new BigDecimal("500000"), "TZS")).isNull();
        assertThat(alertStore.values()).singleElement().satisfies(a -> {
            assertThat(a.getScore()).isEqualTo(50);
            assertThat(a.getSummary()).contains("OWN_PORTFOLIO");
        });
        // the institution uses the field app and nobody visited the customer: frozen, with a case
        devices = 2;
        String frozen = gate.check(tenantId, applicationId, "LA-1", customerId, officer, head.userId(), officer, new BigDecimal("500000"), "TZS");
        assertThat(frozen).startsWith("The payout is frozen for a fraud review (case FR-");
        FraudCase c = caseStore.values().iterator().next();
        assertThat(c.isFreezeDisbursements()).isTrue();
        assertThat(alertStore.values()).singleElement().satisfies(a -> {
            assertThat(a.getScore()).isEqualTo(80);
            assertThat(a.getStatus()).isEqualTo(FraudAlert.Status.ESCALATED);
        });
        // any later payout to the customer, by anyone, waits for the case
        assertThat(gate.check(tenantId, UUID.randomUUID(), "LA-2", customerId, UUID.randomUUID(), head.userId(), head.userId(), BigDecimal.TEN, "TZS"))
                .contains(c.getCaseNo()).contains("frozen while");

        // investigation: a confirmed case needs evidence; the system opened it, so any risk officer may close it
        assertThatThrownBy(() -> cases.close(c.getId(), new FraudCases.CloseRequest(FraudCase.Outcome.CONFIRMED_FRAUD, "x", "y", true), risk)).hasMessageContaining("evidence");
        cases.addNote(c.getId(), new FraudCases.NoteRequest("Field visit", "No business at the declared address; neighbours do not know the customer", null), risk);
        assertThat(c.getStatus()).isEqualTo(FraudCase.Status.INVESTIGATING);
        cases.act(c.getId(), new FraudCases.ActionRequest(FraudAction.Kind.HR_LEGAL, officer, null, "HR-2026-014", "Officer suspended pending inquiry"), risk);
        assertThatThrownBy(() -> cases.act(c.getId(), new FraudCases.ActionRequest(FraudAction.Kind.RECOVER, null, null, "R1", "x"), risk)).hasMessageContaining("amount");
        cases.close(c.getId(), new FraudCases.CloseRequest(FraudCase.Outcome.CONFIRMED_FRAUD, "Officer created a ghost borrower with a relative's ID",
                "Freeze score lowered from 60 to 50 for officers' own portfolios", true), risk);
        assertThat(c.getStatus()).isEqualTo(FraudCase.Status.CLOSED);
        assertThat(c.isFreezeDisbursements()).isFalse();
        assertThat(listed.values()).extracting(BlacklistEntry::getKind).containsExactlyInAnyOrder(BlacklistEntry.Kind.ID_NUMBER, BlacklistEntry.Kind.PHONE);
        assertThat(listed.values()).allSatisfy(b -> assertThat(b.getLabel()).contains("*"));

        // the blacklisted ID cannot be onboarded again; the officer is not told why
        assertThatThrownBy(() -> blacklist.check(tenantId, customer.getIdNumberIndex(), null, "Asha J.", risk.userId())).hasMessage(Blacklist.REFER);
        assertThat(alertStore.values()).anySatisfy(a -> assertThat(a.getRuleCode()).isEqualTo("BLACKLISTED_ONBOARDING"));
        BlacklistEntry entry = listed.values().iterator().next();
        assertThatThrownBy(() -> blacklist.remove(entry.getId(), new Blacklist.RemoveRequest("x"), risk)).hasMessage("You cannot approve a change you made");
        blacklist.remove(entry.getId(), new Blacklist.RemoveRequest("Court cleared the ID holder; the ID was stolen"), head);
        assertThat(entry.getStatus()).isEqualTo(BlacklistEntry.Status.REMOVED);
    }

    @Test
    void aCaseOpenedByAPersonIsClosedByAnotherAndASharedPhoneBlocksOnboarding() {
        FraudAlert ring = alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.RING, "MULE_RING", FraudAlert.Subject.GROUP_OF_CUSTOMERS, customerId, "3 linked",
                70, "3 customers paid out to one wallet", Map.of("members", List.of(Map.of("id", customerId.toString(), "label", "CU-1 Asha"),
                Map.of("id", UUID.randomUUID().toString(), "label", "CU-2 Ali"))), "MULE_RING:abc"));
        FraudCases.CaseView v = cases.open(new FraudCases.OpenRequest(null, "Wallet 0754*** ring", List.of(ring.getId()), null, true, null), risk);
        assertThat(v.subjects()).extracting(FraudCases.SubjectRef::label).contains("CU-1 Asha", "CU-2 Ali");
        assertThat(v.fraudCase().getType()).isEqualTo(FraudAlert.Type.RING);
        assertThat(cases.freezing(tenantId, customerId)).isPresent();
        assertThatThrownBy(() -> cases.close(v.fraudCase().getId(), new FraudCases.CloseRequest(FraudCase.Outcome.NOT_FRAUD, "Family wallet", "none", false), risk))
                .hasMessage("You cannot approve a change you made");
        cases.close(v.fraudCase().getId(), new FraudCases.CloseRequest(FraudCase.Outcome.NOT_FRAUD, "One family's wallet", "Exclude declared household wallets", false), head);
        assertThat(cases.freezing(tenantId, customerId)).isEmpty();

        sharedPhone = 4; // four customers already on the phone: the fifth is refused
        assertThatThrownBy(() -> blacklist.check(tenantId, null, "phone-index", "Neema", risk.userId())).hasMessage(Blacklist.REFER);
        sharedPhone = 2; // the third alerts but is allowed
        blacklist.check(tenantId, null, "phone-index-2", "Juma", risk.userId());
        assertThat(alertStore.values()).filteredOn(a -> a.getRuleCode().equals("SHARED_PHONE_ONBOARDING")).hasSize(2);
    }

    @SuppressWarnings("unchecked")
    private static <T> TypedQuery<T> query(Class<T> type) {
        TypedQuery<T> q = mock(TypedQuery.class);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.setMaxResults(anyInt())).thenReturn(q);
        return q;
    }

    private static <T extends BaseEntity<UUID>> T put(Map<UUID, T> store, T e) {
        if (e.getId() == null) e.setId(UUID.randomUUID());
        if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now());
        store.put(e.getId(), e);
        return e;
    }
}
