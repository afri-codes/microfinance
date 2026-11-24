package tz.com.microfinace.loans.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.services.CommitteeDirectory;
import tz.com.microfinace.loans.entities.ApplicationStatus;
import tz.com.microfinace.loans.entities.ApprovalBand;
import tz.com.microfinace.loans.entities.LoanApplication;
import tz.com.microfinace.loans.repositories.ApprovalBandRepository;
import tz.com.microfinace.loans.repositories.LoanApplicationRepository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ApprovalMatrixTest {
    private final UUID tenantId = UUID.randomUUID(), branchId = UUID.randomUUID();
    private final AuthContext admin = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final List<ApprovalBand> bands = new ArrayList<>();
    private final CommitteeDirectory committees = mock(CommitteeDirectory.class);
    private final LoanApplicationRepository applications = mock(LoanApplicationRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private long insiders = 0;
    private ApprovalMatrix matrix;

    @BeforeEach
    void setUp() {
        ApprovalBandRepository br = mock(ApprovalBandRepository.class);
        when(br.findByTenantIdOrderByFromAmount(tenantId)).thenAnswer(i -> bands.stream().sorted(Comparator.comparing(ApprovalBand::getFromAmount)).toList());
        when(br.save(any())).thenAnswer(i -> { bands.add(i.getArgument(0)); return i.getArgument(0); });
        doAnswer(i -> { bands.clear(); return null; }).when(br).deleteByTenantId(tenantId);
        for (String type : List.of("BRANCH_CREDIT", "HEAD_OFFICE_CREDIT", "BOARD_CREDIT")) {
            when(committees.committeeOfType(tenantId, branchId, type)).thenReturn(Optional.of(new CommitteeDirectory.CommitteeView(UUID.randomUUID(), type, 2, Set.of())));
        }
        EntityManager em = mock(EntityManager.class);
        @SuppressWarnings("unchecked") TypedQuery<Long> q = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(q);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.getSingleResult()).thenAnswer(i -> insiders);
        matrix = new ApprovalMatrix(br, applications, committees, mock(LoanBook.class), events);
        org.springframework.test.util.ReflectionTestUtils.setField(matrix, "entityManager", em);
        matrix.replace(List.of(new ApprovalMatrix.BandRequest(BigDecimal.ZERO, new BigDecimal("5000000"), "SINGLE", 24),
                new ApprovalMatrix.BandRequest(new BigDecimal("5000000"), new BigDecimal("50000000"), "BRANCH_CREDIT", 48),
                new ApprovalMatrix.BandRequest(new BigDecimal("50000000"), null, "HEAD_OFFICE_CREDIT", 72)), admin);
    }

    private LoanApplication application(String amount) {
        LoanApplication a = new LoanApplication();
        a.setId(UUID.randomUUID());
        a.setTenantId(tenantId);
        a.setBranchId(branchId);
        a.setCustomerId(UUID.randomUUID());
        a.setAmount(new BigDecimal(amount));
        a.setApplicationNo("APP-" + amount);
        return a;
    }

    @Test
    void theAmountPicksTheBandAndInsidersGoToTheBoard() {
        assertThat(matrix.route(application("5000000")).level()).isEqualTo("SINGLE");
        assertThat(matrix.route(application("5000000")).committee()).isEmpty();
        assertThat(matrix.route(application("5000001")).level()).isEqualTo("BRANCH_CREDIT");
        ApprovalMatrix.Route top = matrix.route(application("90000000"));
        assertThat(top.level()).isEqualTo("HEAD_OFFICE_CREDIT");
        assertThat(top.slaHours()).isEqualTo(72);
        insiders = 1;
        ApprovalMatrix.Route insider = matrix.route(application("100000"));
        assertThat(insider.level()).isEqualTo("BOARD_CREDIT");
        assertThat(insider.insider()).isTrue();
        when(committees.committeeOfType(tenantId, branchId, "BOARD_CREDIT")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> matrix.route(application("100000"))).hasMessageContaining("insider is decided by the board");
    }

    @Test
    void theMatrixRunsWithoutGapsAndNeverDecidesMoreAtALowerLevel() {
        assertThatThrownBy(() -> matrix.replace(List.of(new ApprovalMatrix.BandRequest(BigDecimal.ZERO, new BigDecimal("100"), "SINGLE", 24),
                new ApprovalMatrix.BandRequest(new BigDecimal("200"), null, "BRANCH_CREDIT", 24)), admin)).hasMessageContaining("without gaps");
        assertThatThrownBy(() -> matrix.replace(List.of(new ApprovalMatrix.BandRequest(BigDecimal.ZERO, new BigDecimal("100"), "BRANCH_CREDIT", 24),
                new ApprovalMatrix.BandRequest(new BigDecimal("100"), null, "SINGLE", 24)), admin)).hasMessageContaining("lower level");
        assertThatThrownBy(() -> matrix.replace(List.of(new ApprovalMatrix.BandRequest(BigDecimal.ZERO, new BigDecimal("100"), "SINGLE", 24)), admin))
                .hasMessageContaining("top band is open-ended");
        assertThat(bands).hasSize(3);
    }

    @Test
    void aRecommendationPastItsTimeIsEscalatedOnce() {
        LoanApplication a = application("20000000");
        matrix.startClock(a);
        assertThat(a.getApprovalLevel()).isEqualTo("BRANCH_CREDIT");
        assertThat(a.getDecisionDueAt()).isAfter(LocalDateTime.now().plusHours(47));
        a.setStatus(ApplicationStatus.RECOMMENDED);
        a.setDecisionDueAt(LocalDateTime.now().minusMinutes(1));
        when(applications.findByStatusAndDecisionDueAtBeforeAndEscalatedAtIsNull(eq(ApplicationStatus.RECOMMENDED), any())).thenReturn(List.of(a));
        assertThat(matrix.escalateOverdue()).isEqualTo(1);
        assertThat(a.getEscalatedAt()).isNotNull();
        verify(events).publishEvent(any(ApprovalMatrix.ApprovalEscalated.class));
    }
}
