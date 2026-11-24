package tz.com.microfinace.remittances.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.remittances.entities.PartnerSettlement;
import tz.com.microfinace.remittances.entities.PartnerStatement;
import tz.com.microfinace.remittances.entities.Remittance;
import tz.com.microfinace.remittances.entities.RemittancePartner;
import tz.com.microfinace.remittances.repositories.PartnerSettlementRepository;
import tz.com.microfinace.remittances.repositories.PartnerStatementRepository;
import tz.com.microfinace.remittances.repositories.RemittancePartnerRepository;
import tz.com.microfinace.remittances.repositories.RemittanceRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PartnerReconciliationTest {
    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext ops = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"), finance = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final RemittancePartner partner = new RemittancePartner();
    private final List<Remittance> remittances = new ArrayList<>();
    private final Map<UUID, PartnerSettlement> settlements = new LinkedHashMap<>();
    private final List<PostingService.Posting> postings = new ArrayList<>();
    private final LocalDate from = LocalDate.now().minusDays(10), to = LocalDate.now();
    private PartnerReconciliation service;

    @BeforeEach
    void setUp() {
        partner.setId(UUID.randomUUID());
        partner.setTenantId(tenantId);
        partner.setName("Mama Money");
        RemittancePartnerRepository pr = mock(RemittancePartnerRepository.class);
        when(pr.findByIdAndTenantId(partner.getId(), tenantId)).thenReturn(Optional.of(partner));
        when(pr.findByTenantIdOrderByName(tenantId)).thenReturn(List.of(partner));
        RemittanceRepository rr = mock(RemittanceRepository.class);
        when(rr.findByTenantIdAndPartnerId(tenantId, partner.getId())).thenAnswer(i -> remittances);
        PartnerSettlementRepository sr = mock(PartnerSettlementRepository.class);
        when(sr.save(any())).thenAnswer(i -> { PartnerSettlement s = i.getArgument(0); if (s.getId() == null) s.setId(UUID.randomUUID()); settlements.put(s.getId(), s); return s; });
        when(sr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(settlements.get(i.getArgument(0))));
        when(sr.findByTenantIdAndPartnerIdAndStatus(tenantId, partner.getId(), PartnerSettlement.Status.POSTED))
                .thenAnswer(i -> settlements.values().stream().filter(s -> s.getStatus() == PartnerSettlement.Status.POSTED).toList());
        PartnerStatementRepository str = mock(PartnerStatementRepository.class);
        Map<UUID, PartnerStatement> statements = new HashMap<>();
        when(str.save(any())).thenAnswer(i -> { PartnerStatement s = i.getArgument(0); if (s.getId() == null) s.setId(UUID.randomUUID()); statements.put(s.getId(), s); return s; });
        when(str.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(statements.get(i.getArgument(0))));
        PostingService posting = mock(PostingService.class);
        when(posting.post(any())).thenAnswer(i -> { postings.add(i.getArgument(0)); JournalResponse j = new JournalResponse(); j.setId(UUID.randomUUID()); return j; });
        LoanBook book = mock(LoanBook.class);
        when(book.channel(any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(new LoanBook.ChannelLeg("1130", null, null));
        service = new PartnerReconciliation(pr, rr, sr, str, posting, book);
        remittance("MM-1", Remittance.Direction.INBOUND, Remittance.Status.CREDITED, "300");
        remittance("MM-2", Remittance.Direction.INBOUND, Remittance.Status.CREDITED, "200");
        remittance("OUT-1", Remittance.Direction.OUTBOUND, Remittance.Status.PAID, "120");
        remittance("MM-3", Remittance.Direction.INBOUND, Remittance.Status.RETURNED, "999"); // reversed: not on account
    }

    private void remittance(String reference, Remittance.Direction d, Remittance.Status s, String amount) {
        Remittance m = new Remittance();
        m.setRemittanceNo("RM-" + reference);
        m.setReference(reference);
        m.setDirection(d);
        m.setStatus(s);
        m.setAmount(new BigDecimal(amount));
        m.setCurrency("USD");
        m.setCreatedAt(LocalDateTime.now().minusDays(3));
        remittances.add(m);
    }

    @Test
    void theSettlementIsPostedByASecondPersonAndThePositionFollows() {
        assertThat(service.balancesByLedgerAccount(tenantId)).containsEntry("1170|USD", new BigDecimal("380"));
        PartnerSettlement s = service.record(new PartnerReconciliation.SettlementRequest(partner.getId(), PartnerSettlement.Direction.RECEIVED, new BigDecimal("380"), "USD",
                LocalDate.now(), "SWIFT-44"), ops);
        assertThatThrownBy(() -> service.decide(s.getId(), true, ops)).hasMessageContaining("cannot approve a change you made");
        service.decide(s.getId(), true, finance);
        assertThat(postings).singleElement().satisfies(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly("1130", "1170"));
        assertThat(service.balancesByLedgerAccount(tenantId)).isEmpty();
    }

    @Test
    void aStatementIsMatchedByReferenceAndItsBreaksMustBeExplainedBySomeoneElse() {
        PartnerStatement st = service.reconcile(new PartnerReconciliation.StatementRequest(partner.getId(), "USD", from, to, new BigDecimal("550"), List.of(
                new PartnerReconciliation.StatementLine(to, "MM-1", new BigDecimal("300")),
                new PartnerReconciliation.StatementLine(to, "MM-2", new BigDecimal("250")),     // they say 250, we credited 200
                new PartnerReconciliation.StatementLine(to, "FEE-OCT", new BigDecimal("0.00")))), ops); // a line we do not know
        assertThat(st.getOurBalance()).isEqualByComparingTo("380");
        assertThat(st.getLines()).extracting(PartnerStatement.Line::getMatch).containsExactly(PartnerStatement.Line.Match.MATCHED,
                PartnerStatement.Line.Match.AMOUNT_MISMATCH, PartnerStatement.Line.Match.UNKNOWN, PartnerStatement.Line.Match.MISSING_FROM_STATEMENT);
        assertThat(st.getLines().get(3).getReference()).isEqualTo("OUT-1");
        assertThat(st.getStatus()).isEqualTo(PartnerStatement.Status.BREAKS);

        assertThatThrownBy(() -> service.resolve(st.getId(), 1, "x", ops)).hasMessageContaining("cannot approve a change you made");
        for (int i = 1; i <= 3; i++) {
            PartnerStatement after = service.resolve(st.getId(), i, "Explained with the partner, ticket MM-77", finance);
            if (i < 3) assertThat(after.getStatus()).isEqualTo(PartnerStatement.Status.BREAKS);
        }
        // ours 380 vs theirs 550: the 50 they overstate on MM-2 and the -120 of OUT-1 they have not booked explain the 170
        assertThat(st.getStatus()).isEqualTo(PartnerStatement.Status.RECONCILED);
        assertThat(st.getReconciledAt()).isNotNull();
    }

    @Test
    void aStatementThatAgreesIsReconciledAtOnce() {
        PartnerStatement st = service.reconcile(new PartnerReconciliation.StatementRequest(partner.getId(), "USD", from, to, new BigDecimal("380"), List.of(
                new PartnerReconciliation.StatementLine(to, "MM-1", new BigDecimal("300")),
                new PartnerReconciliation.StatementLine(to, "MM-2", new BigDecimal("200")),
                new PartnerReconciliation.StatementLine(to, "OUT-1", new BigDecimal("-120")))), ops);
        assertThat(st.getStatus()).isEqualTo(PartnerStatement.Status.RECONCILED);
    }
}
