package tz.com.microfinace.support.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.loans.entities.LoanInstalment;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.dto.TransactionResponse;
import tz.com.microfinace.savings.entities.Channel;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;
import tz.com.microfinace.selfService.entities.Complaint;
import tz.com.microfinace.selfService.repositories.ComplaintRepository;
import tz.com.microfinace.support.entities.ComplaintRemedy;
import tz.com.microfinace.support.repositories.ComplaintNoteRepository;
import tz.com.microfinace.support.repositories.ComplaintRemedyRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ServiceDeskTest {
    private final UUID tenantId = UUID.randomUUID(), customerId = UUID.randomUUID(), accountId = UUID.randomUUID(), loanId = UUID.randomUUID();
    private final AuthContext agent = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"), supervisor = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, Complaint> complaints = new HashMap<>();
    private final Map<UUID, ComplaintRemedy> remedies = new LinkedHashMap<>();
    private final SavingsService savings = mock(SavingsService.class);
    private final LoanInstalment instalment = new LoanInstalment();
    private ServiceDesk desk;

    @BeforeEach
    void setUp() {
        ComplaintRepository cr = mock(ComplaintRepository.class);
        when(cr.save(any())).thenAnswer(i -> { Complaint c = i.getArgument(0); if (c.getId() == null) c.setId(UUID.randomUUID()); if (c.getCreatedAt() == null) c.setCreatedAt(LocalDateTime.now()); complaints.put(c.getId(), c); return c; });
        when(cr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(complaints.get(i.getArgument(0))));
        ComplaintRemedyRepository rr = mock(ComplaintRemedyRepository.class);
        when(rr.save(any())).thenAnswer(i -> { ComplaintRemedy m = i.getArgument(0); if (m.getId() == null) m.setId(UUID.randomUUID()); remedies.put(m.getId(), m); return m; });
        when(rr.findById(any())).thenAnswer(i -> Optional.ofNullable(remedies.get(i.getArgument(0))));
        when(rr.findByComplaintIdOrderByCreatedAt(any())).thenAnswer(i -> remedies.values().stream().filter(m -> m.getComplaintId().equals(i.getArgument(0))).toList());
        instalment.setId(UUID.randomUUID());
        instalment.setLoanId(loanId);
        instalment.setPenaltyDue(new BigDecimal("15000"));
        LoanInstalmentRepository ir = mock(LoanInstalmentRepository.class);
        when(ir.findById(instalment.getId())).thenReturn(Optional.of(instalment));
        instalment.setNumber(2);
        when(ir.findByLoanIdOrderByNumber(loanId)).thenReturn(List.of(instalment));
        SavingsDirectory directory = mock(SavingsDirectory.class);
        when(directory.customerOf(tenantId, accountId)).thenReturn(customerId);
        CustomerService customers = mock(CustomerService.class);
        when(customers.getForKyc(tenantId, customerId)).thenReturn(new CustomerKycView(customerId, tenantId, "CU-1", null, null, "Neema", null, null, null, null, null, null, null,
                null, null, null, Set.of()));
        when(savings.deposit(any(), any(), any(), any())).thenAnswer(i -> { TransactionResponse t = new TransactionResponse(); t.setId(UUID.randomUUID()); return t; });
        EntityManager em = mock(EntityManager.class);
        @SuppressWarnings("unchecked") TypedQuery<Object> q = mock(TypedQuery.class);
        when(em.createQuery(anyString(), any(Class.class))).thenReturn(q);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.getResultList()).thenReturn(List.of(customerId));
        desk = new ServiceDesk(cr, mock(ComplaintNoteRepository.class), rr, ir, savings, directory, customers, mock(GlAccountDirectory.class));
        org.springframework.test.util.ReflectionTestUtils.setField(desk, "entityManager", em);
    }

    @Test
    void theSlaFollowsSeverityUnlessTheRegulatorsDeadlineComesFirst() {
        Complaint c = log(Complaint.Severity.HIGH, null, null);
        assertThat(c.getDueAt().toLocalDate()).isEqualTo(LocalDate.now().plusDays(5));
        assertThatThrownBy(() -> log(Complaint.Severity.LOW, Complaint.Source.REGULATOR, null)).hasMessageContaining("reference and deadline");
        Complaint referral = log(Complaint.Severity.LOW, Complaint.Source.REGULATOR, LocalDate.now().plusDays(3));
        assertThat(referral.getDueAt()).isEqualTo(LocalDate.now().plusDays(3).atTime(17, 0));
    }

    @Test
    void aDisputePausesPenaltiesARemedyNeedsASecondPersonAndClosingNeedsARootCause() {
        Complaint c = desk.log(new ServiceDesk.LogRequest(customerId, "branch", "LOAN_DISPUTE", "Charged a penalty though I paid on time", Complaint.Severity.MEDIUM, null,
                null, null, "LOAN", loanId, 2, new BigDecimal("15000")), agent);
        assertThat(instalment.getPenaltyPaused()).isTrue();
        assertThat(c.getLinkedId()).isEqualTo(loanId);
        ComplaintRemedy waiver = desk.proposeRemedy(c.getId(), new ServiceDesk.RemedyRequest(ComplaintRemedy.Type.PENALTY_WAIVER, new BigDecimal("15000"), null,
                "Payment was received on time; the posting was late"), agent);
        assertThatThrownBy(() -> desk.decideRemedy(waiver.getId(), true, agent)).hasMessage("You cannot approve a change you made");
        assertThatThrownBy(() -> desk.close(c.getId(), Complaint.RootCause.PROCESS_ERROR, "Waived", agent)).hasMessageContaining("waiting for approval");
        desk.decideRemedy(waiver.getId(), true, supervisor);
        assertThat(instalment.getPenaltyDue()).isZero();
        ComplaintRemedy refund = desk.proposeRemedy(c.getId(), new ServiceDesk.RemedyRequest(ComplaintRemedy.Type.REFUND, new BigDecimal("2000"), accountId, "SMS charges"), agent);
        desk.decideRemedy(refund.getId(), true, supervisor);
        verify(savings).deposit(eq(accountId), argThat((TransactionRequest t) -> t.getChannel() == Channel.COMPENSATION), eq("COMPLAINT_REFUND:" + refund.getId()), any());

        desk.propose(c.getId(), "We waived the penalty and refunded the SMS charges", agent);
        assertThatThrownBy(() -> desk.respond(tenantId, customerId, c.getId(), false, null)).hasMessageContaining("why");
        assertThatThrownBy(() -> desk.close(c.getId(), null, null, agent)).hasMessageContaining("root cause");
        Complaint closed = desk.close(c.getId(), Complaint.RootCause.PROCESS_ERROR, null, agent);
        assertThat(closed.getStatus()).isEqualTo(Complaint.Status.RESOLVED);
        assertThat(closed.getWithinSla()).isTrue();
        assertThat(instalment.getPenaltyPaused()).as("penalties resume").isNull();
    }

    @Test
    void theCustomerEscalatesAnUnsatisfactoryAnswerWhichRaisesItsSeverity() {
        Complaint c = log(Complaint.Severity.LOW, null, null);
        desk.propose(c.getId(), "The fee is in the key facts you signed", agent);
        Complaint escalated = desk.respond(tenantId, customerId, c.getId(), false, "Nobody explained the fee to me");
        assertThat(escalated.getStatus()).isEqualTo(Complaint.Status.ESCALATED);
        assertThat(escalated.getSeverity()).isEqualTo(Complaint.Severity.HIGH);
        assertThat(escalated.getDueAt().toLocalDate()).isEqualTo(LocalDate.now().plusDays(5));
    }

    private Complaint log(Complaint.Severity severity, Complaint.Source source, LocalDate deadline) {
        return desk.log(new ServiceDesk.LogRequest(customerId, "PHONE", "FEES", "Unexpected fee", severity, source, deadline == null ? null : "BOT-CP-77", deadline,
                null, null, null, null), agent);
    }
}
