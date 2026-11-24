package tz.com.microfinace.loans.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.loans.dto.RecommendationRequest;
import tz.com.microfinace.loans.entities.FieldVerification;
import tz.com.microfinace.loans.repositories.FieldVerificationRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FieldVerificationTest {
    private final LoanFixture f = new LoanFixture();
    private final FieldVerificationService visits;

    @SuppressWarnings("unchecked")
    FieldVerificationTest() {
        FieldVerificationRepository r = mock(FieldVerificationRepository.class);
        when(r.save(any())).thenAnswer(i -> i.getArgument(0));
        visits = new FieldVerificationService(f.applicationRepository, r);
        EntityManager em = mock(EntityManager.class);
        TypedQuery<Long> q = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(q);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.getSingleResult()).thenReturn(1L);
        org.springframework.test.util.ReflectionTestUtils.setField(visits, "entityManager", em);
    }

    private FieldVerificationService.VisitReport visit(boolean assets, FieldVerification.Outcome outcome) {
        return new FieldVerificationService.VisitReport(LocalDate.now(), new BigDecimal("-2.5164"), new BigDecimal("32.9175"), null, null, List.of(UUID.randomUUID()),
                assets, true, "Shop stock seen, neighbours confirm", outcome);
    }

    @Test
    void anApplicationWaitsForTheVisitBeforeItIsRecommended() {
        f.product.getLoanTerms().setFieldVerificationRequired(true);
        UUID id = f.applicationService.create(f.request("1000000", 12), f.officer).getId();
        f.applicationService.submit(id, f.officer);
        assertThat(f.applications.get(id).getFieldVerification()).isEqualTo("PENDING");
        assertThatThrownBy(() -> f.applicationService.recommend(id, new RecommendationRequest(true, "ok"), f.analyst)).hasMessageContaining("field verification");

        assertThatThrownBy(() -> visits.report(id, visit(false, FieldVerification.Outcome.VERIFIED), f.officer)).hasMessageContaining("VERIFIED only when");
        visits.report(id, visit(true, FieldVerification.Outcome.VERIFIED), f.officer);
        assertThat(f.applicationService.recommend(id, new RecommendationRequest(true, "Visit confirms the business"), f.analyst).getFieldVerification())
                .isEqualTo("VERIFIED");
    }

    @Test
    void productsWithoutTheRequirementSkipIt() {
        UUID id = f.applicationService.create(f.request("1000000", 12), f.officer).getId();
        f.applicationService.submit(id, f.officer);
        assertThat(f.applications.get(id).getFieldVerification()).isNull();
        assertThatThrownBy(() -> visits.report(id, visit(true, FieldVerification.Outcome.VERIFIED), f.officer)).hasMessageContaining("does not ask");
    }
}
