package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.entities.Loan;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.loans.entities.SettlementOffer;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.loans.repositories.LoanRepository;
import tz.com.microfinace.loans.repositories.SettlementOfferRepository;
import tz.com.microfinace.product.services.ProductCatalog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Settlement offers to borrowers in arrears (BP-28 step 7): a discount on penalties and interest if the loan is settled
 * by a date, never on principal. Proposed by recovery, approved by someone else; the early settlement uses it.
 */
@Service
@RequiredArgsConstructor
public class SettlementOfferService {
    private final SettlementOfferRepository offerRepository;
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanBook book;
    private final ProductCatalog productCatalog;

    public record OfferRequest(BigDecimal discount, LocalDate validUntil, String reason) {
    }

    @Transactional
    public SettlementOffer propose(UUID loanId, OfferRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Loan loan = loanRepository.findByIdAndTenantId(loanId, tenantId).orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
        if (loan.getStatus() != LoanStatus.ACTIVE) throw new AfriException("Loan " + loan.getLoanNo() + " is " + loan.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.discount() == null || r.discount().signum() <= 0 || r.validUntil() == null || r.reason() == null || r.reason().isBlank()) {
            throw new AfriException("Give the discount, the date it is valid until and the reason", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.validUntil().isBefore(LocalDate.now()) || r.validUntil().isAfter(LocalDate.now().plusDays(30))) {
            throw new AfriException("An offer is valid for up to 30 days", ResponseEnum.VALIDATION_ERROR);
        }
        var q = book.payoff(loan, instalmentRepository.findByLoanIdOrderByNumber(loanId), productCatalog.getVersion(tenantId, loan.getProductVersionId()),
                LocalDate.now()).quote();
        BigDecimal most = q.getPenalties().add(q.getInterest());
        if (r.discount().compareTo(most) > 0) {
            throw new AfriException("The discount is at most the penalties and interest owed (" + most.toPlainString() + "); principal is not discounted",
                    ResponseEnum.VALIDATION_ERROR);
        }
        SettlementOffer o = new SettlementOffer();
        o.setTenantId(tenantId);
        o.setLoanId(loanId);
        o.setLoanNo(loan.getLoanNo());
        o.setDiscount(r.discount());
        o.setValidUntil(r.validUntil());
        o.setReason(r.reason().trim());
        o.setCreatedBy(ctx.userId());
        return offerRepository.save(o);
    }

    @Transactional
    public SettlementOffer decide(UUID offerId, boolean approve, AuthContext ctx) {
        SettlementOffer o = offerRepository.findByIdAndTenantId(offerId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Offer not found", ResponseEnum.NOT_FOUND));
        if (o.getStatus() != SettlementOffer.Status.PROPOSED) throw new AfriException("The offer is " + o.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(o.getCreatedBy(), ctx.userId());
        if (approve) { // one approved offer per loan at a time
            offerRepository.findFirstByTenantIdAndLoanIdAndStatusOrderByCreatedAtDesc(o.getTenantId(), o.getLoanId(), SettlementOffer.Status.APPROVED).ifPresent(old -> {
                old.setStatus(SettlementOffer.Status.EXPIRED);
                offerRepository.save(old);
            });
        }
        o.setStatus(approve ? SettlementOffer.Status.APPROVED : SettlementOffer.Status.REJECTED);
        o.setApprovedBy(ctx.userId());
        o.setApprovedAt(LocalDateTime.now());
        return offerRepository.save(o);
    }

    @Transactional(readOnly = true)
    public List<SettlementOffer> proposed(AuthContext ctx) {
        return offerRepository.findByTenantIdAndStatusOrderByCreatedAt(requireTenant(ctx), SettlementOffer.Status.PROPOSED);
    }

    /** The approved offer that still holds today, if any. */
    public Optional<SettlementOffer> current(UUID tenantId, UUID loanId) {
        return offerRepository.findFirstByTenantIdAndLoanIdAndStatusOrderByCreatedAtDesc(tenantId, loanId, SettlementOffer.Status.APPROVED)
                .filter(o -> !o.getValidUntil().isBefore(LocalDate.now()));
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
