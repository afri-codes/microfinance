package tz.com.microfinace.audit.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import tz.com.microfinace.audit.dto.ChainVerification;
import tz.com.microfinace.audit.entities.AuditChain;
import tz.com.microfinace.audit.entities.AuditRecord;
import tz.com.microfinace.audit.repositories.AuditChainRepository;
import tz.com.microfinace.audit.repositories.AuditRecordRepository;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.entities.LoanInstalment;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.savings.entities.SavingsAccount;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuditTrailTest {
    private final UUID ziwa = UUID.randomUUID(), mwanga = UUID.randomUUID();
    private final AuthContext auditor = new AuthContext(UUID.randomUUID(), ziwa, null, "ADMIN");
    private final AuthContext platform = new AuthContext(UUID.randomUUID(), null, null, "PLATFORM");

    private final List<AuditRecord> records = new ArrayList<>();
    private final Map<String, AuditChain> chains = new HashMap<>();
    private final AuditRecordRepository recordRepository = mock(AuditRecordRepository.class);
    private final AuditChainRepository chainRepository = mock(AuditChainRepository.class);
    private AuditSealer sealer;
    private AuditService service;

    @BeforeEach
    void setUp() {
        sealer = new AuditSealer(recordRepository, chainRepository, mock(org.springframework.jdbc.core.JdbcTemplate.class));
        service = new AuditService(recordRepository, chainRepository, mock(AuditWriter.class));
        when(recordRepository.findTop1000BySealedFalseOrderByIdAsc()).thenAnswer(inv -> records.stream().filter(r -> !r.isSealed()).limit(1000).toList());
        when(chainRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(chains.get(inv.<String>getArgument(0))));
        when(chainRepository.saveAll(any())).thenAnswer(inv -> {
            inv.<Iterable<AuditChain>>getArgument(0).forEach(c -> chains.put(c.getChainKey(), c));
            return List.of();
        });
        when(recordRepository.chain(anyBoolean(), any(), anyLong(), any())).thenAnswer(inv -> {
            boolean p = inv.getArgument(0);
            UUID t = inv.getArgument(1);
            long after = inv.getArgument(2);
            Pageable page = inv.getArgument(3);
            return records.stream().filter(r -> r.isSealed() && (p ? r.getTenantId() == null : Objects.equals(r.getTenantId(), t)) && r.getChainIndex() > after)
                    .sorted(Comparator.comparing(AuditRecord::getChainIndex)).limit(page.getPageSize()).toList();
        });
    }

    @Test
    void eachTenantGetsItsOwnUnbrokenChainAndLateRecordsJoinAtTheEnd() {
        add(ziwa, "CREATE", "{\"amount\": 1000}");
        add(mwanga, "CREATE", null);
        add(ziwa, "UPDATE", "{\"status\": \"ACTIVE\"}");
        assertThat(sealer.seal()).isEqualTo(3);
        add(ziwa, "LOGIN_SUCCESS", null);
        sealer.seal();

        ChainVerification v = service.verify(null, auditor);
        assertThat(v.intact()).isTrue();
        assertThat(v.verified()).isEqualTo(3);
        assertThat(v.headHash()).isEqualTo(chains.get(ziwa.toString()).getLastHash());
        assertThat(records.stream().filter(r -> r.getTenantId().equals(mwanga)).findFirst().orElseThrow().getChainIndex()).isEqualTo(1);
        assertThat(records.get(0).getPrevHash()).isEqualTo(AuditChain.GENESIS);
        assertThat(records.get(2).getPrevHash()).isEqualTo(records.get(0).getHash());
    }

    @Test
    void anEditedRemovedOrTruncatedRecordIsFound() {
        for (int i = 0; i < 5; i++) add(ziwa, "UPDATE", "{\"balance\": " + i + "}");
        sealer.seal();

        records.get(2).setNewValue("{\"balance\": 1000000}");
        ChainVerification edited = service.verify(null, auditor);
        assertThat(edited.intact()).isFalse();
        assertThat(edited.brokenAt()).isEqualTo(3);
        assertThat(edited.reason()).contains("content does not match");

        records.get(2).setNewValue("{\"balance\": 2}");
        AuditRecord removed = records.remove(1);
        assertThat(service.verify(null, auditor).reason()).contains("record 2 is missing");

        records.add(1, removed);
        records.remove(4);
        assertThat(service.verify(null, auditor).reason()).contains("records removed at the end");
    }

    @Test
    void staffSeeOnlyTheirInstitutionAndPlatformStaffMayNameOne() {
        assertThatThrownBy(() -> service.verify(mwanga, auditor)).hasMessageContaining("another institution");
        when(recordRepository.search(anyBoolean(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());

        service.search(new AuditService.Filter("Loan", " ", null, null, null, LocalDate.of(2026, 11, 1), null), null, auditor, PageRequest.of(0, 10));
        verify(recordRepository).search(eq(false), eq(ziwa), eq("Loan"), isNull(), isNull(), isNull(), isNull(), any(), any(), any());
        service.search(new AuditService.Filter(null, null, null, null, null, null, null), null, platform, PageRequest.of(0, 10));
        verify(recordRepository).search(eq(true), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), any(), any(), any());
        service.search(new AuditService.Filter(null, null, null, null, null, null, null), mwanga, platform, PageRequest.of(0, 10));
        verify(recordRepository).search(eq(false), eq(mwanga), isNull(), isNull(), isNull(), isNull(), isNull(), any(), any(), any());
    }

    @Test
    void valuesKeepScalarsMaskSecretsAndOnlyRealChangesCount() {
        String[] names = {"accountNo", "ledgerBalance", "status", "passwordHash", "pinCode", "keepingDays", "updatedAt", "openedOn"};
        Object[] before = {"SA-1", new BigDecimal("100.00"), LoanStatus.ACTIVE, "x", "1234", 7, LocalDateTime.now(), LocalDate.of(2026, 1, 2)};
        Object[] after = {"SA-1", new BigDecimal("100.0"), LoanStatus.CLOSED, "y", "1234", 7, LocalDateTime.now().plusSeconds(1), LocalDate.of(2026, 1, 2)};

        int[] changed = AuditValues.changed(names, before, after, null);
        assertThat(changed).containsExactly(2, 3); // 100.00 = 100.0; updatedAt is bookkeeping
        assertThat(AuditValues.json(names, after, changed)).isEqualTo("{\"passwordHash\":\"*****\",\"status\":\"CLOSED\"}");
        assertThat(AuditValues.json(names, after, null)).contains("\"pinCode\":\"*****\"", "\"keepingDays\":7", "\"openedOn\":\"2026-01-02\"")
                .doesNotContain("updatedAt");
    }

    @Test
    void tenantComesFromTheRecordAndDerivedRowsAreLeftOut() {
        SavingsAccount a = new SavingsAccount();
        a.setTenantId(ziwa);
        assertThat(AuditEntityListener.tenant(a, new String[0], new Object[0])).isEqualTo(ziwa);
        assertThat(AuditEntityListener.tenant(new Object(), new String[]{"account"}, new Object[]{a})).isEqualTo(ziwa);
        assertThat(AuditEntityListener.audited(a)).isTrue();
        assertThat(AuditEntityListener.audited(new LoanInstalment())).isFalse();
        assertThat(AuditEntityListener.audited(new AuditRecord())).isFalse();
        assertThat(AuditRequestInterceptor.isExport("/api/reports/loan-portfolio/export")).isTrue();
        assertThat(AuditRequestInterceptor.isExport("/api/savings-accounts/1/statement")).isTrue();
        assertThat(AuditRequestInterceptor.isExport("/api/loans/1")).isFalse();
    }

    private void add(UUID tenant, String action, String newValue) {
        AuditRecord r = new AuditRecord();
        r.setId((long) records.size() + 1);
        r.setTenantId(tenant);
        r.setOccurredAt(LocalDateTime.of(2026, 11, 14, 9, 0).plusSeconds(records.size()));
        r.setActorType("USER");
        r.setAction(action);
        r.setEntityType("SavingsAccount");
        r.setEntityId("SA-1");
        r.setNewValue(newValue);
        records.add(r);
    }
}
