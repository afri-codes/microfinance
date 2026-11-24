package tz.com.microfinace.legalRecovery.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.delinquency.services.DelinquencyService;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.legalRecovery.entities.LegalCase;
import tz.com.microfinace.legalRecovery.entities.LegalCost;
import tz.com.microfinace.legalRecovery.entities.LegalStep;
import tz.com.microfinace.legalRecovery.repositories.LegalCaseRepository;
import tz.com.microfinace.legalRecovery.repositories.LegalCostRepository;
import tz.com.microfinace.legalRecovery.repositories.LegalStepRepository;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.loans.services.LoanWriteOffService;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Legal escalation, repossession and sale (BP-29). Recovery recommends legal action on a loan past the thresholds
 * (days past due, amount) once soft recovery has been tried (collection actions on record); legal approves and assigns
 * it (internal legal, an advocate or an auction house). Every step is recorded with its date and documents; costs are
 * recorded by one person and paid on another's approval (Dr recoverable recovery costs). The sale is recorded and, on a
 * second person's approval, its proceeds are applied: costs first, then the loan (penalties, interest, principal by the
 * lending engine's allocation; a written-off loan as a recovery), any surplus refunded to the customer. A shortfall is
 * pursued from the guarantors or recommended for write-off.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LegalRecovery implements SubledgerSource {
    public static final String RECOVERY_COSTS = "1380";
    static final String SUSPENSE = "2410";
    static final int MIN_DPD = 90;

    private final LegalCaseRepository caseRepository;
    private final LegalStepRepository stepRepository;
    private final LegalCostRepository costRepository;
    private final LoanService loanService;
    private final LoanWriteOffService writeOffService;
    private final DelinquencyService delinquencyService;
    private final SavingsService savingsService;
    private final SavingsDirectory savingsDirectory;
    private final LoanBook loanBook;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    @PersistenceContext
    private EntityManager entityManager;

    public record Recommendation(UUID loanId, String reason) {
    }

    public record StepRequest(LegalStep.Type type, LocalDate date, String note, List<UUID> fileIds, String assetDescription, java.math.BigDecimal valuation) {
    }

    public record CostRequest(String description, BigDecimal amount, UUID invoiceFileId) {
    }

    public record SaleRequest(BigDecimal proceeds, String buyer, LocalDate soldOn, String reference) {
    }

    public record CaseView(LegalCase legalCase, List<LegalStep> steps, List<LegalCost> costs, BigDecimal owedNow) {
    }

    // ---------------------------------------------------------------- the case

    @Transactional
    public LegalCase recommend(Recommendation r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.loanId() == null || blank(r.reason())) throw new AfriException("Give the loan and why legal action is needed", ResponseEnum.VALIDATION_ERROR);
        Object[] l = entityManager.createQuery("select l.loanNo, l.customerId, l.branchId, l.currency, l.dpd, l.status from Loan l where l.id = :id and l.tenantId = :t", Object[].class)
                .setParameter("id", r.loanId()).setParameter("t", tenantId).getResultList().stream().findFirst()
                .orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
        String status = String.valueOf(l[5]);
        if (!"ACTIVE".equals(status) && !"WRITTEN_OFF".equals(status)) throw new AfriException("The loan is " + status, ResponseEnum.VALIDATION_ERROR);
        int dpd = (Integer) l[4];
        if ("ACTIVE".equals(status) && dpd < MIN_DPD) throw new AfriException("Legal action starts from " + MIN_DPD + " days past due; the loan is " + dpd, ResponseEnum.VALIDATION_ERROR);
        Long tried = entityManager.createQuery("select count(a) from CollectionAction a, DelinquencyCase c where a.caseId = c.id and c.loanId = :l", Long.class)
                .setParameter("l", r.loanId()).getSingleResult();
        if (tried == 0) throw new AfriException("Soft recovery comes first: no collection action is on record for this loan", ResponseEnum.VALIDATION_ERROR);
        if (caseRepository.existsByTenantIdAndLoanIdAndStatusIn(tenantId, r.loanId(), EnumSet.complementOf(EnumSet.of(LegalCase.Status.REJECTED, LegalCase.Status.CLOSED)))) {
            throw new AfriException("The loan already has an open legal case", ResponseEnum.VALIDATION_ERROR);
        }
        LegalCase c = new LegalCase();
        c.setTenantId(tenantId);
        c.setCaseNo(DocumentNumbers.next("LGL", no -> caseRepository.existsByTenantIdAndCaseNo(tenantId, no)));
        c.setLoanId(r.loanId());
        c.setLoanNo((String) l[0]);
        c.setCustomerId((UUID) l[1]);
        c.setBranchId((UUID) l[2]);
        c.setCurrency((String) l[3]);
        c.setDpdAtRecommendation(dpd);
        c.setOutstandingAtRecommendation(owed(c));
        c.setReason(r.reason().trim());
        c.setRecommendedBy(ctx.userId());
        c.setCreatedBy(ctx.userId());
        return caseRepository.save(c);
    }

    /** Legal approves (and assigns) or rejects, by someone other than who recommended it. */
    @Transactional
    public LegalCase decide(UUID id, boolean approve, LegalCase.Assignee assignee, String assigneeName, String comment, AuthContext ctx) {
        LegalCase c = find(id, ctx);
        if (c.getStatus() != LegalCase.Status.RECOMMENDED) throw new AfriException("The case is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(c.getRecommendedBy(), ctx.userId());
        if (approve && (assignee == null || blank(assigneeName))) throw new AfriException("Assign it: internal legal, an advocate or an auction house, by name", ResponseEnum.VALIDATION_ERROR);
        if (!approve && blank(comment)) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        c.setStatus(approve ? LegalCase.Status.IN_PROGRESS : LegalCase.Status.REJECTED);
        c.setAssignee(approve ? assignee : null);
        c.setAssigneeName(approve ? assigneeName.trim() : null);
        c.setDecidedBy(ctx.userId());
        c.setDecidedAt(LocalDateTime.now());
        c.setDecisionComment(blank(comment) ? null : comment.trim());
        if (approve) glAccounts.ensureDefaultAccount(c.getTenantId(), RECOVERY_COSTS, ctx.userId());
        return caseRepository.save(c);
    }

    /** A step with its date and documents; repossession needs the inventory, photos and witnesses' signatures; valuation its value. */
    @Transactional
    public LegalStep step(UUID id, StepRequest r, AuthContext ctx) {
        LegalCase c = find(id, ctx);
        if (c.getStatus() != LegalCase.Status.IN_PROGRESS) throw new AfriException("The case is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.type() == null || r.date() == null || blank(r.note())) throw new AfriException("Give the step, its date and what happened", ResponseEnum.VALIDATION_ERROR);
        if (r.date().isAfter(LocalDate.now())) throw new AfriException("A step is recorded once it happened", ResponseEnum.VALIDATION_ERROR);
        List<UUID> files = r.fileIds() == null ? List.of() : r.fileIds();
        for (UUID f : files) requireFile(c.getTenantId(), f);
        if (r.type() == LegalStep.Type.REPOSSESSED) {
            if (blank(r.assetDescription()) || files.isEmpty()) {
                throw new AfriException("A repossession needs the asset and its inventory, with the photos and the witnesses' signed statement as files", ResponseEnum.VALIDATION_ERROR);
            }
            c.setAssetDescription(r.assetDescription().trim());
            c.setRepossessedOn(r.date());
        }
        if (r.type() == LegalStep.Type.VALUED) {
            if (r.valuation() == null || r.valuation().signum() <= 0 || c.getRepossessedOn() == null) throw new AfriException("Value a repossessed asset, with its value", ResponseEnum.VALIDATION_ERROR);
            c.setValuation(r.valuation());
        }
        caseRepository.save(c);
        LegalStep s = new LegalStep();
        s.setCaseId(c.getId());
        s.setType(r.type());
        s.setStepDate(r.date());
        s.setNote(r.note().trim());
        s.setFileIds(files.isEmpty() ? null : String.join(",", files.stream().map(UUID::toString).toList()));
        s.setCreatedBy(ctx.userId());
        return stepRepository.save(s);
    }

    @Transactional
    public LegalCost recordCost(UUID id, CostRequest r, AuthContext ctx) {
        LegalCase c = find(id, ctx);
        if (c.getStatus() != LegalCase.Status.IN_PROGRESS && c.getStatus() != LegalCase.Status.SALE_PENDING) throw new AfriException("The case is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r == null || blank(r.description()) || r.amount() == null || r.amount().signum() <= 0) throw new AfriException("Give what the cost is and a positive amount", ResponseEnum.VALIDATION_ERROR);
        if (r.invoiceFileId() != null) requireFile(c.getTenantId(), r.invoiceFileId());
        LegalCost k = new LegalCost();
        k.setCaseId(c.getId());
        k.setDescription(r.description().trim());
        k.setAmount(r.amount());
        k.setInvoiceFileId(r.invoiceFileId());
        k.setRecordedBy(ctx.userId());
        k.setCreatedBy(ctx.userId());
        return costRepository.save(k);
    }

    /** Paid on a second person's approval: Dr recoverable recovery costs; Cr bank. */
    @Transactional
    public LegalCost approveCost(UUID costId, boolean approve, String bankReference, AuthContext ctx) {
        LegalCost k = costRepository.findById(costId).orElseThrow(() -> new AfriException("Cost not found", ResponseEnum.NOT_FOUND));
        LegalCase c = find(k.getCaseId(), ctx);
        if (k.getStatus() != LegalCost.Status.RECORDED) throw new AfriException("The cost is " + k.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(k.getRecordedBy(), ctx.userId());
        k.setApprovedBy(ctx.userId());
        if (!approve) {
            k.setStatus(LegalCost.Status.REJECTED);
            return costRepository.save(k);
        }
        if (blank(bankReference)) throw new AfriException("Give the payment reference", ResponseEnum.VALIDATION_ERROR);
        String bank = loanBook.channel(c.getTenantId(), c.getBranchId(), Channel.BANK, ctx.userId(), false, k.getAmount(), c.getCurrency()).accountCode();
        postingService.post(new PostingService.Posting(c.getTenantId(), "LEGAL_COST:" + k.getId(), "LEGAL_COST_PAID", LocalDate.now(),
                "Legal cost on " + c.getCaseNo() + " (" + c.getLoanNo() + "): " + k.getDescription(), c.getCurrency(),
                List.of(PostingService.Line.debit(RECOVERY_COSTS, c.getBranchId(), k.getAmount()), PostingService.Line.credit(bank, c.getBranchId(), k.getAmount())), ctx.userId()));
        k.setStatus(LegalCost.Status.PAID);
        k.setBankReference(bankReference.trim());
        return costRepository.save(k);
    }

    /** The sale is recorded; a second person approves it and the proceeds are applied. */
    @Transactional
    public LegalCase recordSale(UUID id, SaleRequest r, AuthContext ctx) {
        LegalCase c = find(id, ctx);
        if (c.getStatus() != LegalCase.Status.IN_PROGRESS) throw new AfriException("The case is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (c.getRepossessedOn() == null || c.getValuation() == null) throw new AfriException("Repossess and value the asset before selling it", ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.proceeds() == null || r.proceeds().signum() <= 0 || blank(r.buyer()) || r.soldOn() == null || blank(r.reference())) {
            throw new AfriException("Give the proceeds, the buyer, the date and the bank reference of the proceeds", ResponseEnum.VALIDATION_ERROR);
        }
        c.setSaleProceeds(r.proceeds());
        c.setBuyer(r.buyer().trim());
        c.setSoldOn(r.soldOn());
        c.setSaleReference(r.reference().trim());
        c.setSaleRecordedBy(ctx.userId());
        c.setStatus(LegalCase.Status.SALE_PENDING);
        return caseRepository.save(c);
    }

    /**
     * Approved by someone else: the proceeds (received in the bank) pay the case's costs, then the loan; a surplus goes
     * to the customer's savings account (or is held for them); a shortfall is recorded for the next step.
     */
    @Transactional
    public LegalCase approveSale(UUID id, AuthContext ctx) {
        LegalCase c = find(id, ctx);
        if (c.getStatus() != LegalCase.Status.SALE_PENDING) throw new AfriException("The case is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(c.getSaleRecordedBy(), ctx.userId());
        if (c.getSaleProceeds().compareTo(c.getValuation().multiply(new BigDecimal("0.7"))) < 0) { // for the audit of forced sales
            log.warn("LEGAL_SALE {} at {} is below 70% of the valuation {}", c.getCaseNo(), c.getSaleProceeds(), c.getValuation());
        }
        BigDecimal left = c.getSaleProceeds();
        String bank = loanBook.channel(c.getTenantId(), c.getBranchId(), Channel.BANK, ctx.userId(), true, left, c.getCurrency()).accountCode();
        BigDecimal costs = unrecoveredCosts(c).min(left);
        if (costs.signum() > 0) { // the recovery costs first
            postingService.post(new PostingService.Posting(c.getTenantId(), "LEGAL_COSTS_RECOVERED:" + c.getId(), "LEGAL_COSTS_RECOVERED", LocalDate.now(),
                    "Recovery costs of " + c.getCaseNo() + " from the sale (" + c.getSaleReference() + ")", c.getCurrency(),
                    List.of(PostingService.Line.debit(bank, c.getBranchId(), costs), PostingService.Line.credit(RECOVERY_COSTS, c.getBranchId(), costs)), ctx.userId()));
            left = left.subtract(costs);
        }
        boolean writtenOff = "WRITTEN_OFF".equals(loanStatus(c));
        BigDecimal owed = owed(c);
        BigDecimal toLoan = left.min(owed);
        if (toLoan.signum() > 0) { // penalties, interest, principal by the engine's allocation; a written-off loan as recovery income
            RepaymentRequest repay = new RepaymentRequest(toLoan, Channel.BANK, c.getSaleReference(), "Proceeds of the sale of " + c.getAssetDescription() + " (" + c.getCaseNo() + ")");
            if (writtenOff) writeOffService.recover(c.getLoanId(), repay, "LEGAL_SALE:" + c.getId(), ctx);
            else loanService.repay(c.getLoanId(), repay, "LEGAL_SALE:" + c.getId(), ctx);
            left = left.subtract(toLoan);
        }
        if (left.signum() > 0) { // more than the customer owed: theirs
            Optional<UUID> account = savingsDirectory.openAccountsOf(c.getTenantId(), c.getCustomerId()).stream().findFirst();
            if (account.isPresent()) {
                savingsService.deposit(account.get(), new TransactionRequest(left, tz.com.microfinace.savings.entities.Channel.BANK, c.getSaleReference(),
                        "Surplus of the sale of " + c.getAssetDescription() + " after the loan (" + c.getCaseNo() + ")", null, null, null, null), "LEGAL_SURPLUS:" + c.getId(), ctx);
            } else {
                postingService.post(new PostingService.Posting(c.getTenantId(), "LEGAL_SURPLUS:" + c.getId(), "LEGAL_SURPLUS_HELD", LocalDate.now(),
                        "Surplus of the sale on " + c.getCaseNo() + " held for the customer (no savings account)", c.getCurrency(),
                        List.of(PostingService.Line.debit(bank, c.getBranchId(), left), PostingService.Line.credit(SUSPENSE, c.getBranchId(), left)), ctx.userId()));
            }
        }
        c.setCostsRecovered(costs);
        c.setAppliedToLoan(toLoan);
        c.setSurplusRefunded(left);
        c.setShortfall(owed.subtract(toLoan).max(BigDecimal.ZERO));
        c.setStatus(LegalCase.Status.SOLD);
        log.info("LEGAL_SALE {} on {}: proceeds {}, costs {}, loan {}, surplus {}, shortfall {}", c.getCaseNo(), c.getLoanNo(), c.getSaleProceeds(), costs, toLoan, left, c.getShortfall());
        return caseRepository.save(c);
    }

    /** After the sale: the shortfall pursued from the guarantors, recommended for write-off, or none; the case closes. */
    @Transactional
    public LegalCase close(UUID id, String shortfallAction, AuthContext ctx) {
        LegalCase c = find(id, ctx);
        if (c.getStatus() != LegalCase.Status.SOLD && c.getStatus() != LegalCase.Status.IN_PROGRESS) throw new AfriException("The case is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        BigDecimal shortfall = owed(c);
        if (shortfall.signum() > 0) {
            if ("GUARANTORS".equals(shortfallAction)) {
                UUID delinquency = entityManager.createQuery("select c.id from DelinquencyCase c where c.loanId = :l order by c.openedOn desc", UUID.class)
                        .setParameter("l", c.getLoanId()).setMaxResults(1).getResultList().stream().findFirst()
                        .orElseThrow(() -> new AfriException("No collections case to notify the guarantors from", ResponseEnum.VALIDATION_ERROR));
                delinquencyService.notifyGuarantors(delinquency, ctx);
                c.setShortfallAction("Guarantors notified of the shortfall of " + shortfall.toPlainString());
            } else if ("WRITE_OFF".equals(shortfallAction)) {
                if ("WRITTEN_OFF".equals(loanStatus(c))) throw new AfriException("The loan is already written off", ResponseEnum.VALIDATION_ERROR);
                writeOffService.recommend(c.getLoanId(), new LoanWriteOffService.WriteOffRequest("Shortfall after legal sale " + c.getCaseNo(),
                        "Legal case " + c.getCaseNo() + ": " + (c.getAssetDescription() == null ? "no asset sold" : c.getAssetDescription() + " sold for " + c.getSaleProceeds())), ctx);
                c.setShortfallAction("Recommended for write-off: shortfall " + shortfall.toPlainString());
            } else {
                throw new AfriException(shortfall.toPlainString() + " is still owed: pursue the GUARANTORS or recommend a WRITE_OFF", ResponseEnum.VALIDATION_ERROR);
            }
        }
        c.setShortfall(shortfall);
        c.setStatus(LegalCase.Status.CLOSED);
        return caseRepository.save(c);
    }

    @Transactional(readOnly = true)
    public List<LegalCase> cases(AuthContext ctx) {
        return caseRepository.findTop200ByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    @Transactional(readOnly = true)
    public CaseView get(UUID id, AuthContext ctx) {
        LegalCase c = find(id, ctx);
        return new CaseView(c, stepRepository.findByCaseIdOrderByStepDateAscCreatedAtAsc(c.getId()), costRepository.findByCaseIdOrderByCreatedAt(c.getId()), owed(c));
    }

    // ---------------------------------------------------------------- reconciliation: recovery costs to recover

    @Override
    public String name() {
        return "Recoverable recovery costs";
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (LegalCase c : caseRepository.findTop200ByTenantIdOrderByCreatedAtDesc(tenantId)) {
            BigDecimal open = unrecoveredCosts(c);
            if (open.signum() != 0) out.merge(RECOVERY_COSTS + "|" + c.getCurrency(), open, BigDecimal::add);
        }
        return out;
    }

    @Override
    public boolean debitNormal() {
        return true;
    }

    // ---------------------------------------------------------------- helpers

    private BigDecimal unrecoveredCosts(LegalCase c) {
        BigDecimal paid = costRepository.findByCaseIdOrderByCreatedAt(c.getId()).stream().filter(k -> k.getStatus() == LegalCost.Status.PAID)
                .map(LegalCost::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return paid.subtract(c.getCostsRecovered() == null ? BigDecimal.ZERO : c.getCostsRecovered());
    }

    /** What the customer owes now: the schedule's outstanding, or a written-off loan's balance less recoveries. */
    private BigDecimal owed(LegalCase c) {
        if ("WRITTEN_OFF".equals(loanStatus(c))) {
            BigDecimal v = entityManager.createQuery("select coalesce(sum(w.amountPrincipal + w.amountInterest + coalesce(w.amountPenalties, 0) - coalesce(w.recoveredAmount, 0)), 0)"
                    + " from LoanWriteOff w where w.loanId = :id", BigDecimal.class).setParameter("id", c.getLoanId()).getSingleResult();
            return v == null ? BigDecimal.ZERO : v.max(BigDecimal.ZERO);
        }
        if (!"ACTIVE".equals(loanStatus(c))) return BigDecimal.ZERO;
        BigDecimal v = entityManager.createQuery("select coalesce(sum(i.principalDue - i.principalPaid + i.interestDue - i.interestPaid + i.feeDue - i.feePaid"
                + " + i.penaltyDue - i.penaltyPaid), 0) from LoanInstalment i where i.loanId = :id", BigDecimal.class).setParameter("id", c.getLoanId()).getSingleResult();
        return v == null ? BigDecimal.ZERO : v;
    }

    private String loanStatus(LegalCase c) {
        return String.valueOf(entityManager.createQuery("select l.status from Loan l where l.id = :id", Object.class).setParameter("id", c.getLoanId()).getSingleResult());
    }

    private LegalCase find(UUID id, AuthContext ctx) {
        return caseRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Legal case not found", ResponseEnum.NOT_FOUND));
    }

    private void requireFile(UUID tenantId, UUID fileId) {
        Long n = entityManager.createQuery("select count(u) from Upload u where u.id = :id and u.tenantId = :t", Long.class)
                .setParameter("id", fileId).setParameter("t", tenantId).getSingleResult();
        if (n == 0) throw new AfriException("File " + fileId + " not found", ResponseEnum.NOT_FOUND);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
