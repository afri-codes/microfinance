package tz.com.microfinace.ecl.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.ecl.entities.LoanFlag;
import tz.com.microfinace.ecl.repositories.LoanFlagRepository;
import tz.com.microfinace.loans.services.LoanEvent;

import java.time.LocalDateTime;

/**
 * IFRS 9 staging follows restructures (BP-24 -> BP-54): a restructured loan is flagged RESTRUCTURED (stage 2) until it
 * is cured by on-time payments, when the flag is cleared.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RestructureFlags {
    private final LoanFlagRepository flagRepository;

    @EventListener
    @Transactional
    public void on(LoanEvent e) {
        if (e.type() == LoanEvent.Type.LOAN_RESTRUCTURED) {
            if (flagRepository.existsByTenantIdAndLoanIdAndKindAndClearedAtIsNull(e.tenantId(), e.id(), LoanFlag.Kind.RESTRUCTURED)) return;
            LoanFlag f = new LoanFlag();
            f.setTenantId(e.tenantId());
            f.setLoanId(e.id());
            f.setLoanNo(e.reference());
            f.setKind(LoanFlag.Kind.RESTRUCTURED);
            f.setReason("Restructured (BP-24)");
            f.setCreatedBy(e.actorId());
            flagRepository.save(f);
        } else if (e.type() == LoanEvent.Type.LOAN_RESTRUCTURE_CURED || e.type() == LoanEvent.Type.LOAN_CLOSED || e.type() == LoanEvent.Type.LOAN_WRITTEN_OFF) {
            flagRepository.findByTenantIdAndClearedAtIsNullOrderByCreatedAtDesc(e.tenantId()).stream()
                    .filter(f -> f.getLoanId().equals(e.id()) && f.getKind() == LoanFlag.Kind.RESTRUCTURED).forEach(f -> {
                        f.setClearedAt(LocalDateTime.now());
                        f.setClearedBy(e.actorId());
                        f.setClearReason(e.type() == LoanEvent.Type.LOAN_RESTRUCTURE_CURED ? "Cured: on-time payments since the restructure" : "Loan ended");
                        flagRepository.save(f);
                    });
        }
    }
}
