package tz.com.microfinace.loans.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.loans.entities.Loan;
import tz.com.microfinace.loans.repositories.LoanRepository;
import tz.com.microfinace.payments.entities.MobilePayout;
import tz.com.microfinace.payments.services.MobilePayoutSettled;

import java.time.LocalDate;
import java.util.List;

/**
 * A disbursement sent to the customer's wallet is confirmed (BP-22 steps 6-8): the amount leaves "mobile money payouts in
 * transit" (2496) for the mobile-money float, or for the account a person named when it was paid another way. Posted
 * once per payout (the payout id is the posting's idempotency key).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LoanPayoutSettlement {
    private final LoanRepository loanRepository;
    private final LoanBook book;

    @EventListener
    @Transactional
    public void on(MobilePayoutSettled e) {
        if (e.kind() != MobilePayout.Kind.LOAN_DISBURSEMENT || !e.paid()) return;
        Loan loan = loanRepository.findByIdAndTenantId(e.targetId(), e.tenantId()).orElse(null);
        if (loan == null) {
            log.error("Payout {} settled for unknown loan {}", e.reference(), e.targetId());
            return;
        }
        String from = e.paidFromAccount() != null ? e.paidFromAccount() : book.settings(e.tenantId()).getMobileMoneyAccountCode();
        book.post(loan, "MOBILE_PAYOUT_SETTLED:" + e.payoutId(), "MOBILE_PAYOUT_SETTLED", "Disbursement paid to the wallet (" + e.reference() + ")", LocalDate.now(),
                List.of(book.debit(loan, LoanBook.MOBILE_PAYOUT_CLEARING, e.amount()), book.credit(loan, from, e.amount())), e.actorId());
        log.info("Disbursement of {} paid out ({}), {} {} from {}", loan.getLoanNo(), e.reference(), e.amount(), e.currency(), from);
    }
}
