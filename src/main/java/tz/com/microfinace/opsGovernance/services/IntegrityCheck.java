package tz.com.microfinace.opsGovernance.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import tz.com.microfinace.accounting.services.LedgerBalances;
import tz.com.microfinace.audit.dto.ChainVerification;
import tz.com.microfinace.audit.services.AuditService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.eod.services.EodService;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.entities.TenantStatus;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Data integrity after an incident, a restore or a failover, and every day (BP-74 step 5, BP-75): each institution's
 * ledger balances in every book, its audit chain is intact and its subledgers agree with the ledger; the platform's
 * own audit chain too. A failure is published as {@link IntegrityFailed}, which raises an incident.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrityCheck {
    static final AuthContext SYSTEM = new AuthContext(null, null, null, "SYSTEM");

    private final TenantService tenantService;
    private final LedgerBalances ledgerBalances;
    private final AuditService auditService;
    private final EodService eodService;
    private final ApplicationEventPublisher eventPublisher;

    public record TenantResult(UUID tenantId, String institution, boolean ledgerBalanced, boolean auditIntact, String auditProblem, List<String> breaks) {
        public boolean ok() {
            return ledgerBalanced && auditIntact && breaks.isEmpty();
        }
    }

    public record Result(LocalDateTime at, boolean platformAuditIntact, String platformAuditProblem, List<TenantResult> tenants) {
        public boolean ok() {
            return platformAuditIntact && tenants.stream().allMatch(TenantResult::ok);
        }

        public List<TenantResult> failures() {
            return tenants.stream().filter(t -> !t.ok()).toList();
        }
    }

    /** @param raiseIncidents publish failures (scheduled and manual runs); false when only measuring (resilience tests decide themselves) */
    public Result run(boolean raiseIncidents) {
        List<TenantResult> out = new ArrayList<>();
        for (TenantResponse t : tenantService.getTenants(TenantStatus.ACTIVE, Pageable.unpaged()).getContent()) {
            boolean balanced;
            List<String> breaks;
            try {
                balanced = ledgerBalances.balanced(t.getId());
                breaks = eodService.reconciliationBreaks(t.getId());
            } catch (RuntimeException e) {
                balanced = false;
                breaks = List.of("the check could not run: " + e.getMessage());
            }
            ChainVerification chain = auditService.verify(t.getId(), SYSTEM);
            out.add(new TenantResult(t.getId(), t.getLegalName(), balanced, chain.intact(), chain.reason(), breaks));
        }
        ChainVerification platform = auditService.verify(null, SYSTEM);
        Result r = new Result(LocalDateTime.now(), platform.intact(), platform.reason(), out);
        if (!r.ok()) {
            log.error("Integrity check failed: {}", r.failures());
            if (raiseIncidents) eventPublisher.publishEvent(new IntegrityFailed(r));
        }
        return r;
    }

    public record IntegrityFailed(Result result) {
    }
}
