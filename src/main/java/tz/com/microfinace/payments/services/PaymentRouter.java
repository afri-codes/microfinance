package tz.com.microfinace.payments.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.payments.entities.TargetType;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Finds and posts to the account a payment is for (BP-35 step 4): a loan number → repayment, a savings account number →
 * deposit, a customer number → that customer's only active loan, else their only savings account. Called outside a
 * transaction, so a refused posting leaves the money to go to suspense.
 */
@Component
@RequiredArgsConstructor
public class PaymentRouter {
    /** Postings made from payment-service results carry this user id. */
    static final UUID SYSTEM_USER = new UUID(0L, 0L);

    private final LoanPortfolio loanPortfolio;
    private final LoanService loanService;
    private final SavingsDirectory savingsDirectory;
    private final SavingsService savingsService;
    private final CustomerService customerService;
    private final PostingService postingService;
    private final OrgUnitDirectory orgUnitDirectory;

    public record Target(TargetType type, UUID id) {
    }

    public Optional<Target> resolve(UUID tenantId, String reference) {
        if (reference == null || reference.isBlank()) return Optional.empty();
        String ref = reference.trim().toUpperCase(Locale.ROOT);
        Optional<UUID> loan = loanPortfolio.loanIdByNumber(tenantId, ref);
        if (loan.isPresent()) return Optional.of(new Target(TargetType.LOAN, loan.get()));
        Optional<UUID> account = savingsDirectory.accountIdByNumber(tenantId, ref);
        if (account.isPresent()) return Optional.of(new Target(TargetType.SAVINGS, account.get()));
        Optional<UUID> customer = customerService.idByNumber(tenantId, ref);
        if (customer.isPresent()) {
            List<UUID> loans = loanPortfolio.activeLoansOf(tenantId, customer.get());
            if (loans.size() == 1) return Optional.of(new Target(TargetType.LOAN, loans.get(0)));
            List<UUID> accounts = savingsDirectory.openAccountsOf(tenantId, customer.get());
            if (loans.isEmpty() && accounts.size() == 1) return Optional.of(new Target(TargetType.SAVINGS, accounts.get(0)));
        }
        return Optional.empty();
    }

    /** Posts money collected for the target; returns the loan or savings transaction id. Throws when the account refuses it. */
    public UUID post(UUID tenantId, Target target, BigDecimal amount, String externalRef, String narration, UUID actorId) {
        AuthContext ctx = new AuthContext(actorId, tenantId, null, "SYSTEM");
        if (target.type() == TargetType.LOAN) {
            return loanService.repay(target.id(), new RepaymentRequest(amount, tz.com.microfinace.loans.entities.Channel.MOBILE_MONEY, externalRef, narration),
                    null, ctx).getId();
        }
        return savingsService.deposit(target.id(), new TransactionRequest(amount, tz.com.microfinace.savings.entities.Channel.MOBILE_MONEY, externalRef,
                narration, null, null, null), null, ctx).getId();
    }

    /** Dr clearing, Cr suspense (or the reverse): money collected that no account has taken yet. */
    public UUID suspense(UUID tenantId, BigDecimal amount, String currency, String clearingAccount, String suspenseAccount, boolean intoSuspense,
                         String eventKey, String description, UUID actorId) {
        UUID headOffice = orgUnitDirectory.headOffice(tenantId)
                .orElseThrow(() -> new AfriException("The institution has no head office to book suspense at", ResponseEnum.VALIDATION_ERROR));
        PostingService.Line clearing = intoSuspense ? PostingService.Line.debit(clearingAccount, headOffice, amount)
                : PostingService.Line.credit(clearingAccount, headOffice, amount);
        PostingService.Line suspense = intoSuspense ? PostingService.Line.credit(suspenseAccount, headOffice, amount)
                : PostingService.Line.debit(suspenseAccount, headOffice, amount);
        return postingService.post(new PostingService.Posting(tenantId, eventKey, intoSuspense ? "PAYMENT_UNIDENTIFIED" : "PAYMENT_SUSPENSE_CLEARED",
                LocalDate.now(), description, currency, List.of(clearing, suspense), actorId)).getId();
    }
}
