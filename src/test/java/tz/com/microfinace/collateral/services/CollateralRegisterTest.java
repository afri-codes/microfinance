package tz.com.microfinace.collateral.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.collateral.entities.CollateralAsset;
import tz.com.microfinace.collateral.entities.CollateralPledge;
import tz.com.microfinace.collateral.entities.CollateralValuation;
import tz.com.microfinace.collateral.repositories.CollateralAssetRepository;
import tz.com.microfinace.collateral.repositories.CollateralPledgeRepository;
import tz.com.microfinace.collateral.repositories.CollateralSettingsRepository;
import tz.com.microfinace.collateral.repositories.CollateralValuationRepository;
import tz.com.microfinace.loans.entities.CollateralType;
import tz.com.microfinace.loans.services.CollateralGate;
import tz.com.microfinace.loans.services.LoanEvent;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CollateralRegisterTest {
    private final UUID tenantId = UUID.randomUUID(), borrower = UUID.randomUUID(), applicationId = UUID.randomUUID(), loanId = UUID.randomUUID(), file = UUID.randomUUID();
    private final AuthContext officer = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"), manager = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, CollateralAsset> assets = new LinkedHashMap<>();
    private final Map<UUID, CollateralValuation> valuations = new LinkedHashMap<>();
    private final Map<UUID, CollateralPledge> pledges = new LinkedHashMap<>();
    private final SavingsService savings = mock(SavingsService.class);
    private String applicationStatus = "SUBMITTED";
    private CollateralRegister register;

    @BeforeEach
    void setUp() {
        CollateralAssetRepository ar = mock(CollateralAssetRepository.class);
        when(ar.save(any())).thenAnswer(i -> { CollateralAsset a = i.getArgument(0); if (a.getId() == null) a.setId(UUID.randomUUID()); assets.put(a.getId(), a); return a; });
        when(ar.findById(any())).thenAnswer(i -> Optional.ofNullable(assets.get(i.getArgument(0))));
        when(ar.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(assets.get(i.getArgument(0))));
        when(ar.findFirstByTenantIdAndTypeAndReferenceIgnoreCaseAndStatusNot(eq(tenantId), any(), anyString(), any())).thenAnswer(i -> assets.values().stream()
                .filter(a -> a.getType() == i.getArgument(1) && a.getReference().equalsIgnoreCase(i.getArgument(2)) && a.getStatus() != i.getArgument(3)).findFirst());
        CollateralValuationRepository vr = mock(CollateralValuationRepository.class);
        when(vr.save(any())).thenAnswer(i -> { CollateralValuation v = i.getArgument(0); if (v.getId() == null) v.setId(UUID.randomUUID()); valuations.put(v.getId(), v); return v; });
        when(vr.findById(any())).thenAnswer(i -> Optional.ofNullable(valuations.get(i.getArgument(0))));
        when(vr.existsByAssetIdAndStatus(any(), any())).thenAnswer(i -> valuations.values().stream().anyMatch(v -> v.getAssetId().equals(i.getArgument(0)) && v.getStatus() == i.getArgument(1)));
        CollateralPledgeRepository pr = mock(CollateralPledgeRepository.class);
        when(pr.save(any())).thenAnswer(i -> { CollateralPledge p = i.getArgument(0); if (p.getId() == null) p.setId(UUID.randomUUID()); pledges.put(p.getId(), p); return p; });
        when(pr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(pledges.get(i.getArgument(0))));
        when(pr.findByTenantIdAndApplicationId(eq(tenantId), any())).thenAnswer(i -> pledges.values().stream().filter(p -> p.getApplicationId().equals(i.getArgument(1))).toList());
        when(pr.findByLoanId(any())).thenAnswer(i -> pledges.values().stream().filter(p -> i.getArgument(0).equals(p.getLoanId())).toList());
        when(pr.findByAssetIdAndStatusIn(any(), any())).thenAnswer(i -> pledges.values().stream()
                .filter(p -> p.getAssetId().equals(i.getArgument(0)) && ((Collection<?>) i.getArgument(1)).contains(p.getStatus())).toList());
        CollateralSettingsRepository sr = mock(CollateralSettingsRepository.class);
        when(sr.findByTenantId(any())).thenReturn(Optional.empty());

        EntityManager em = mock(EntityManager.class);
        when(em.createQuery(anyString(), any(Class.class))).thenAnswer(i -> query(i.getArgument(0)));
        register = new CollateralRegister(ar, vr, pr, sr, savings);
        org.springframework.test.util.ReflectionTestUtils.setField(register, "entityManager", em);
    }

    @SuppressWarnings("unchecked")
    private TypedQuery<Object> query(String jpql) {
        TypedQuery<Object> q = mock(TypedQuery.class);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.setMaxResults(anyInt())).thenReturn(q);
        Object result;
        if (jpql.contains("from Customer") || jpql.contains("from Upload")) result = 1L;
        else if (jpql.startsWith("select x.applicationNo")) result = new Object[]{"APP-1", borrower, "TZS", applicationStatus};
        else if (jpql.startsWith("select x.status")) result = applicationStatus;
        else if (jpql.startsWith("select l.applicationId")) result = new Object[]{applicationId, "LN-1"};
        else throw new IllegalStateException("unexpected query " + jpql);
        when(q.getSingleResult()).thenReturn(result);
        when(q.getResultList()).thenAnswer(x -> List.of(result));
        return q;
    }

    private CollateralAsset land(String reference) {
        return register.register(new CollateralRegister.AssetRequest(borrower, CollateralType.LAND, "Plot 12 Ilemela", reference, "Mwanza", "TZS",
                null, null, null, null, List.of(file)), officer);
    }

    private void value(CollateralAsset a, String market, String forcedSale) {
        CollateralValuation v = register.recordValuation(a.getId(), new CollateralRegister.ValuationRequest("Mwanza Valuers Ltd", LocalDate.now().minusDays(3),
                new BigDecimal(market), new BigDecimal(forcedSale), file), officer);
        register.decideValuation(v.getId(), true, null, manager);
    }

    @Test
    void anAssetIsRegisteredOnceAndItsValuationNeedsASecondPerson() {
        CollateralAsset a = land("TD-4471");
        assertThat(a.getAssetNo()).startsWith("COL-");
        assertThatThrownBy(() -> land("td-4471")).hasMessageContaining("already registered");
        CollateralValuation v = register.recordValuation(a.getId(), new CollateralRegister.ValuationRequest("Valuer", LocalDate.now(),
                new BigDecimal("10000000"), new BigDecimal("7000000"), file), officer);
        assertThatThrownBy(() -> register.decideValuation(v.getId(), true, null, officer)).hasMessageContaining("cannot approve a change you made");
        assertThat(a.getForcedSaleValue()).isNull();
        register.decideValuation(v.getId(), true, null, manager);
        assertThat(a.getForcedSaleValue()).isEqualByComparingTo("7000000");
        assertThatThrownBy(() -> register.recordValuation(a.getId(), new CollateralRegister.ValuationRequest("Valuer", LocalDate.now(),
                new BigDecimal("5000000"), new BigDecimal("6000000"), file), officer)).hasMessageContaining("not above the market value");
    }

    @Test
    void aPledgeIsLimitedToTheFreeForcedSaleValueAndTheCoverIsCheckedBeforeApproval() {
        CollateralAsset a = land("TD-1");
        assertThatThrownBy(() -> register.pledge(new CollateralRegister.PledgeRequest(a.getId(), applicationId, null, null), officer)).hasMessageContaining("accepted valuation");
        value(a, "10000000", "6000000");
        assertThatThrownBy(() -> register.pledge(new CollateralRegister.PledgeRequest(a.getId(), applicationId, new BigDecimal("6000001"), null), officer))
                .hasMessageContaining("at most 6000000");
        register.pledge(new CollateralRegister.PledgeRequest(a.getId(), applicationId, new BigDecimal("4000000"), null), officer);
        assertThat(a.getStatus()).isEqualTo(CollateralAsset.Status.PLEDGED);
        assertThat(register.available(a)).isEqualByComparingTo("2000000");

        CollateralGate.Cover cover = register.cover(tenantId, applicationId, new BigDecimal("5000000"));
        assertThat(cover.pledges()).isEqualTo(1);
        assertThat(cover.problems()).singleElement().asString().contains("below the 100% cover");
        assertThat(register.cover(tenantId, applicationId, new BigDecimal("4000000")).problems()).isEmpty();
        assertThat(register.cover(tenantId, UUID.randomUUID(), new BigDecimal("4000000")).pledges()).isZero();
    }

    @Test
    void theLienIsPerfectedBySomeoneElseBeforeThePayoutAndReleasedByTwoPeopleOnceRepaid() {
        CollateralAsset a = land("TD-2");
        value(a, "10000000", "6000000");
        CollateralPledge p = register.pledge(new CollateralRegister.PledgeRequest(a.getId(), applicationId, null, null), officer);
        assertThat(p.getAmount()).isEqualByComparingTo("6000000");
        assertThatThrownBy(() -> register.requirePerfected(tenantId, applicationId)).hasMessageContaining("not perfected");
        assertThatThrownBy(() -> register.perfect(p.getId(), new CollateralRegister.Perfection("Land Registry Mwanza", "CH-88", file), officer)).hasMessageContaining("cannot approve a change you made");
        assertThatThrownBy(() -> register.perfect(p.getId(), new CollateralRegister.Perfection("Land Registry Mwanza", null, file), manager)).hasMessageContaining("registered");
        register.perfect(p.getId(), new CollateralRegister.Perfection("Land Registry Mwanza", "CH-88", file), manager);
        register.requirePerfected(tenantId, applicationId);

        applicationStatus = "DISBURSED";
        register.on(new LoanEvent(LoanEvent.Type.LOAN_DISBURSED, tenantId, loanId, "LN-1", borrower, BigDecimal.TEN, officer.userId()));
        assertThat(p.getStatus()).isEqualTo(CollateralPledge.Status.ACTIVE);
        assertThat(p.getLoanNo()).isEqualTo("LN-1");
        assertThatThrownBy(() -> register.requestRelease(p.getId(), file, officer)).hasMessageContaining("still running");
        assertThatThrownBy(() -> register.withdraw(a.getId(), "returned", officer)).hasMessageContaining("no lien");

        register.on(new LoanEvent(LoanEvent.Type.LOAN_CLOSED, tenantId, loanId, "LN-1", borrower, BigDecimal.TEN, null));
        assertThat(p.getStatus()).isEqualTo(CollateralPledge.Status.RELEASE_DUE);
        assertThatThrownBy(() -> register.requestRelease(p.getId(), null, officer)).hasMessageContaining("discharge letter");
        register.requestRelease(p.getId(), file, officer);
        assertThatThrownBy(() -> register.approveRelease(p.getId(), officer)).hasMessageContaining("cannot approve a change you made");
        register.approveRelease(p.getId(), manager);
        assertThat(p.getStatus()).isEqualTo(CollateralPledge.Status.RELEASED);
        assertThat(a.getStatus()).isEqualTo(CollateralAsset.Status.REGISTERED);
        assertThat(register.available(a)).isEqualByComparingTo("6000000");
    }

    @Test
    void aThirdPartysAssetNeedsTheirConsentAndARejectedApplicationFreesTheAsset() {
        CollateralAsset a = register.register(new CollateralRegister.AssetRequest(UUID.randomUUID(), CollateralType.VEHICLE, "Toyota Hilux", "T 123 ABC", null, "TZS",
                null, null, null, null, null), officer);
        value(a, "30000000", "20000000");
        assertThatThrownBy(() -> register.pledge(new CollateralRegister.PledgeRequest(a.getId(), applicationId, null, null), officer)).hasMessageContaining("consent");
        CollateralPledge p = register.pledge(new CollateralRegister.PledgeRequest(a.getId(), applicationId, null, file), officer);
        register.on(new LoanEvent(LoanEvent.Type.LOAN_REJECTED, tenantId, applicationId, "APP-1", borrower, BigDecimal.TEN, manager.userId()));
        assertThat(p.getStatus()).isEqualTo(CollateralPledge.Status.CANCELLED);
        assertThat(a.getStatus()).isEqualTo(CollateralAsset.Status.REGISTERED);
        verifyNoInteractions(savings);
    }

    @Test
    void anExpiredApplicationsLienNoLongerHoldsTheValue() {
        CollateralAsset a = land("TD-3");
        value(a, "10000000", "6000000");
        register.pledge(new CollateralRegister.PledgeRequest(a.getId(), applicationId, null, null), officer);
        assertThat(register.available(a)).isZero();
        applicationStatus = "EXPIRED";
        assertThat(register.available(a)).isEqualByComparingTo("6000000");
        a.setValuedOn(LocalDate.now().minusMonths(13));
        applicationStatus = "SUBMITTED";
        assertThatThrownBy(() -> register.pledge(new CollateralRegister.PledgeRequest(a.getId(), UUID.randomUUID(), null, null), officer)).hasMessageContaining("12 months");
    }
}
