package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.services.OfferPdf;
import tz.com.microfinace.loans.entities.CloseReason;
import tz.com.microfinace.loans.entities.Loan;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.loans.repositories.LoanRepository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The clearance certificate of a repaid loan (BP-26): issued once the loan is closed paid off, settled early or
 * refinanced, stating the borrower, the loan, what was paid and that nothing is owed, with the liens released or due for
 * release.
 */
@Service
@RequiredArgsConstructor
public class ClearanceCertificate {
    private final LoanRepository loanRepository;
    private final CustomerService customerService;
    private final tz.com.microfinace.tenant.services.TenantService tenantService;
    @PersistenceContext
    private EntityManager entityManager;

    @Transactional(readOnly = true)
    public byte[] pdf(UUID loanId, AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        Loan loan = loanRepository.findByIdAndTenantId(loanId, ctx.tenantId()).orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
        if (loan.getStatus() != LoanStatus.CLOSED || loan.getCloseReason() == null || loan.getCloseReason() == CloseReason.CANCELLED_COOLING_OFF) {
            throw new AfriException("A clearance certificate is issued for a loan repaid in full; " + loan.getLoanNo() + " is " + loan.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        CustomerKycView c = customerService.getForKyc(loan.getTenantId(), loan.getCustomerId());
        var tenant = tenantService.getTenant(loan.getTenantId());
        BigDecimal paid = entityManager.createQuery("select coalesce(sum(i.principalPaid + i.interestPaid + i.feePaid + i.penaltyPaid), 0) from LoanInstalment i where i.loanId = :l",
                BigDecimal.class).setParameter("l", loan.getId()).getSingleResult();
        List<Object[]> liens = entityManager.createQuery("select a.assetNo, a.description, p.status from CollateralPledge p, CollateralAsset a where p.assetId = a.id and p.loanId = :l",
                Object[].class).setParameter("l", loan.getId()).getResultList();
        List<String> lines = new ArrayList<>();
        lines.add("This certifies that " + c.displayName() + " (customer " + c.customerNo() + (c.idNumber() == null ? "" : ", ID " + c.idNumber()) + ")");
        lines.add("has repaid loan " + loan.getLoanNo() + " of " + loan.getCurrency() + " " + loan.getPrincipal().toPlainString() + " disbursed on " + loan.getDisbursedOn() + ".");
        lines.add("The loan was closed on " + loan.getClosedOn() + " (" + loan.getCloseReason().name().replace('_', ' ').toLowerCase() + "); "
                + loan.getCurrency() + " " + paid.toPlainString() + " was paid in total and nothing is owed on it.");
        List<List<String>> rows = new ArrayList<>();
        for (Object[] l : liens) rows.add(List.of(String.valueOf(l[0]), String.valueOf(l[1]), "RELEASED".equals(String.valueOf(l[2])) ? "Released" : "Release in progress"));
        if (!rows.isEmpty()) lines.add("Collateral pledged to this loan is released as listed below.");
        lines.add("Issued by " + tenant.getLegalName() + ".");
        return OfferPdf.report(tenant.getLegalName(), "Loan clearance certificate", lines,
                rows.isEmpty() ? List.of() : List.of(new OfferPdf.ReportTable("Collateral", List.of("Asset", "Description", "Lien"), rows)));
    }
}
