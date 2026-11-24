package tz.com.microfinace.insurance.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.insurance.entities.*;
import tz.com.microfinace.insurance.repositories.*;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanEvent;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.loans.services.LoanWriteOffService;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.FeeBasis;
import tz.com.microfinace.product.entities.FeeType;
import tz.com.microfinace.product.entities.ProductFee;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Micro-insurance on loans (BP-45). A cover links a loan product to an insurer and to the product fee (type INSURANCE)
 * that carries the premium; the premium is collected at payout into premiums payable (2500), never income. Each loan of
 * the product gets a policy, registered with the insurer by API (or by batch, the insurer's numbers recorded), whose
 * premium is remitted monthly by two people. A claim is filed with documents, decided by the insurer, and its payout
 * applied to the loan first, any surplus to the beneficiary. Credit cover ends with the loan; fixed-term cover is listed
 * for renewal and lapses when not renewed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Insurance implements SubledgerSource {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final InsurerRepository insurerRepository;
    private final InsuranceCoverRepository coverRepository;
    private final InsurancePolicyRepository policyRepository;
    private final PremiumRemittanceRepository remittanceRepository;
    private final InsuranceClaimRepository claimRepository;
    private final ProductCatalog productCatalog;
    private final LoanService loanService;
    private final LoanWriteOffService writeOffService;
    private final SavingsService savingsService;
    private final LoanBook loanBook;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final PlatformTransactionManager transactionManager;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    @PersistenceContext
    private EntityManager entityManager;

    public record InsurerRequest(String name, String licenceRef, String apiUrl, String claimsContact, UUID branchId) {
    }

    public record CoverRequest(UUID productId, UUID insurerId, InsuranceCover.CoverType coverType, String feeCode, Integer termMonths) {
    }

    public record ClaimRequest(UUID policyId, InsuranceClaim.ClaimType claimType, LocalDate eventDate, String description, List<UUID> fileIds, UUID beneficiaryAccountId) {
    }

    // ---------------------------------------------------------------- insurers and covers (staff)

    @Transactional
    public Insurer addInsurer(InsurerRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || blank(r.name()) || blank(r.licenceRef()) || r.branchId() == null) throw new AfriException("Give the insurer's name, licence and the branch that books it", ResponseEnum.VALIDATION_ERROR);
        Insurer i = new Insurer();
        i.setTenantId(tenantId);
        i.setName(r.name().trim());
        i.setLicenceRef(r.licenceRef().trim());
        i.setApiUrl(blank(r.apiUrl()) ? null : r.apiUrl().trim().replaceAll("/+$", ""));
        i.setClaimsContact(blank(r.claimsContact()) ? null : r.claimsContact().trim());
        i.setBranchId(r.branchId());
        i.setCreatedBy(ctx.userId());
        glAccounts.ensureDefaultAccount(tenantId, LoanBook.INSURANCE_PAYABLE, ctx.userId());
        return insurerRepository.save(i);
    }

    /** The product must carry the premium as an INSURANCE fee collected at payout (the product rules enforce how). */
    @Transactional
    public InsuranceCover addCover(CoverRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.productId() == null || r.insurerId() == null || r.coverType() == null || blank(r.feeCode())) {
            throw new AfriException("Give the loan product, the insurer, the kind of cover and the product fee that carries the premium", ResponseEnum.VALIDATION_ERROR);
        }
        insurerRepository.findByIdAndTenantId(r.insurerId(), tenantId).orElseThrow(() -> new AfriException("Insurer not found", ResponseEnum.NOT_FOUND));
        VersionResponse v = productCatalog.requireSellable(tenantId, r.productId(), null, LocalDate.now());
        String code = r.feeCode().trim().toUpperCase(Locale.ROOT);
        if (Optional.ofNullable(v.getFees()).orElse(List.of()).stream().noneMatch(f -> f.getCode().equals(code) && f.getType() == FeeType.INSURANCE)) {
            throw new AfriException(v.getProductName() + " has no INSURANCE fee " + code + " to carry the premium", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.termMonths() != null && (r.termMonths() < 1 || r.termMonths() > 60)) throw new AfriException("Cover lasts 1 to 60 months", ResponseEnum.VALIDATION_ERROR);
        // one cover of each kind per product: an active one is ended first (changing insurer); an ended one is taken up again
        InsuranceCover existing = coverRepository.findByTenantIdAndProductIdAndCoverType(tenantId, r.productId(), r.coverType()).orElse(null);
        if (existing != null && existing.isActive()) {
            String insurer = insurerRepository.findById(existing.getInsurerId()).map(Insurer::getName).orElse("an insurer");
            throw new AfriException(v.getProductName() + " already has " + r.coverType() + " cover with " + insurer + ": end it first to change insurer", ResponseEnum.VALIDATION_ERROR);
        }
        InsuranceCover c = existing != null ? existing : new InsuranceCover();
        c.setTenantId(tenantId);
        c.setProductId(r.productId());
        c.setInsurerId(r.insurerId());
        c.setCoverType(r.coverType());
        c.setFeeCode(code);
        c.setTermMonths(r.termMonths());
        c.setActive(true);
        c.setCreatedBy(ctx.userId());
        return coverRepository.save(c);
    }

    /** New loans of the product no longer get this cover; policies already written run on. */
    @Transactional
    public InsuranceCover endCover(UUID coverId, AuthContext ctx) {
        InsuranceCover c = coverRepository.findById(coverId).filter(x -> x.getTenantId().equals(requireTenant(ctx)))
                .orElseThrow(() -> new AfriException("Cover not found", ResponseEnum.NOT_FOUND));
        c.setActive(false);
        c.setUpdatedBy(ctx.userId());
        return coverRepository.save(c);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> setup(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return Map.of("insurers", insurerRepository.findByTenantIdOrderByName(tenantId), "covers", coverRepository.findByTenantId(tenantId));
    }

    // ---------------------------------------------------------------- policies

    /** A covered loan was paid out: its policies, with the premium the payout put in premiums payable. */
    @EventListener
    public void on(LoanEvent e) {
        switch (e.type()) {
            case LOAN_DISBURSED -> createPolicies(e.tenantId(), e.id());
            case LOAN_FULLY_PAID, LOAN_CLOSED, LOAN_WRITTEN_OFF, LOAN_CANCELLED_COOLING_OFF -> endCreditCover(e.id());
            default -> { }
        }
    }

    /** After the payout is committed: registered with insurers that take policies by API. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void registerAfterPayout(LoanEvent e) {
        if (e.type() != LoanEvent.Type.LOAN_DISBURSED) return;
        TransactionTemplate t = new TransactionTemplate(transactionManager);
        t.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        for (InsurancePolicy p : policyRepository.findByLoanId(e.id())) {
            if (p.getStatus() != InsurancePolicy.Status.PENDING_REGISTRATION) continue;
            Insurer i = insurerRepository.findById(p.getInsurerId()).orElseThrow();
            if (i.getApiUrl() == null) continue; // registered by batch file
            String no = registerByApi(i, p);
            if (no != null) t.executeWithoutResult(s -> policyRepository.findById(p.getId()).ifPresent(x -> activate(x, no)));
        }
    }

    void createPolicies(UUID tenantId, UUID loanId) {
        Object[] l = entityManager.createQuery("select l.productId, l.productVersionId, l.principal, l.currency, l.disbursedOn, l.maturityDate, l.customerId, l.loanNo"
                + " from Loan l where l.id = :id", Object[].class).setParameter("id", loanId).getSingleResult();
        List<InsuranceCover> covers = coverRepository.findByTenantIdAndProductIdAndActiveTrue(tenantId, (UUID) l[0]);
        if (covers.isEmpty()) return;
        VersionResponse v = productCatalog.getVersion(tenantId, (UUID) l[1]);
        BigDecimal principal = (BigDecimal) l[2];
        for (InsuranceCover c : covers) {
            if (policyRepository.existsByLoanIdAndCoverId(loanId, c.getId())) continue;
            ProductFee fee = Optional.ofNullable(v.getFees()).orElse(List.of()).stream().filter(f -> f.getCode().equals(c.getFeeCode()) && f.getType() == FeeType.INSURANCE)
                    .findFirst().orElse(null);
            if (fee == null) {
                log.warn("INSURANCE: product version of {} has no fee {}: no policy", l[7], c.getFeeCode());
                continue;
            }
            BigDecimal premium = (fee.getBasis() == FeeBasis.PERCENT ? principal.multiply(fee.getValue()).divide(BigDecimal.valueOf(100)) : fee.getValue())
                    .setScale(2, RoundingMode.HALF_UP);
            InsurancePolicy p = new InsurancePolicy();
            p.setTenantId(tenantId);
            p.setPolicyRef(DocumentNumbers.next("POL", no -> policyRepository.existsByTenantIdAndPolicyRef(tenantId, no)));
            p.setCoverId(c.getId());
            p.setInsurerId(c.getInsurerId());
            p.setCoverType(c.getCoverType());
            p.setLoanId(loanId);
            p.setLoanNo((String) l[7]);
            p.setCustomerId((UUID) l[6]);
            p.setSumInsured(principal);
            p.setPremium(premium);
            p.setCurrency((String) l[3]);
            p.setStartDate((LocalDate) l[4]);
            p.setEndDate(c.getTermMonths() == null ? (LocalDate) l[5] : ((LocalDate) l[4]).plusMonths(c.getTermMonths()));
            policyRepository.save(p);
            log.info("INSURANCE_POLICY {} {} on {}: sum insured {}, premium {}", p.getPolicyRef(), c.getCoverType(), p.getLoanNo(), principal, premium);
        }
    }

    /** Registered by the insurer's batch: its policy number recorded. */
    @Transactional
    public InsurancePolicy recordRegistration(UUID policyId, String insurerPolicyNo, AuthContext ctx) {
        InsurancePolicy p = policy(policyId, ctx);
        if (p.getStatus() != InsurancePolicy.Status.PENDING_REGISTRATION) throw new AfriException("The policy is " + p.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (blank(insurerPolicyNo)) throw new AfriException("Give the insurer's policy number", ResponseEnum.VALIDATION_ERROR);
        return activate(p, insurerPolicyNo.trim());
    }

    /** The registration batch for an insurer that takes files: pending policies as CSV. */
    @Transactional(readOnly = true)
    public String registrationBatch(UUID insurerId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        StringBuilder csv = new StringBuilder("policy_ref,loan_no,cover,sum_insured,premium,currency,start_date,end_date\r\n");
        for (InsurancePolicy p : policyRepository.findByTenantIdAndStatusOrderByCreatedAt(tenantId, InsurancePolicy.Status.PENDING_REGISTRATION)) {
            if (!p.getInsurerId().equals(insurerId)) continue;
            csv.append(String.join(",", p.getPolicyRef(), p.getLoanNo(), p.getCoverType().name(), p.getSumInsured().toPlainString(), p.getPremium().toPlainString(),
                    p.getCurrency(), p.getStartDate().toString(), p.getEndDate().toString())).append("\r\n");
        }
        return csv.toString();
    }

    @Transactional(readOnly = true)
    public List<InsurancePolicy> policies(InsurancePolicy.Status status, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return status == null ? policyRepository.findTop200ByTenantIdOrderByCreatedAtDesc(tenantId) : policyRepository.findByTenantIdAndStatusOrderByCreatedAt(tenantId, status);
    }

    /** Fixed-term cover ending in the next 30 days: renewal reminders. */
    @Transactional(readOnly = true)
    public List<InsurancePolicy> renewalsDue(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return policyRepository.findByTenantIdAndStatusAndEndDateBetween(tenantId, InsurancePolicy.Status.ACTIVE, LocalDate.now(), LocalDate.now().plusDays(30)).stream()
                .filter(p -> coverRepository.findById(p.getCoverId()).map(c -> c.getTermMonths() != null).orElse(false)).toList();
    }

    /** Cover past its end: credit cover expires; fixed-term cover not renewed lapses. */
    @Transactional
    public int closeEnded(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        int n = 0;
        for (InsurancePolicy p : policyRepository.findByTenantIdAndStatusAndEndDateBefore(tenantId, InsurancePolicy.Status.ACTIVE, LocalDate.now())) {
            boolean fixedTerm = coverRepository.findById(p.getCoverId()).map(c -> c.getTermMonths() != null).orElse(false);
            p.setStatus(fixedTerm ? InsurancePolicy.Status.LAPSED : InsurancePolicy.Status.EXPIRED);
            policyRepository.save(p);
            n++;
        }
        return n;
    }

    // ---------------------------------------------------------------- premiums to the insurer

    @Transactional
    public PremiumRemittance prepareRemittance(UUID insurerId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Insurer i = insurerRepository.findByIdAndTenantId(insurerId, tenantId).orElseThrow(() -> new AfriException("Insurer not found", ResponseEnum.NOT_FOUND));
        if (remittanceRepository.existsByInsurerIdAndStatus(i.getId(), PremiumRemittance.Status.PREPARED)) throw new AfriException("A remittance to " + i.getName() + " waits to be paid", ResponseEnum.VALIDATION_ERROR);
        // premiums of registered policies (and of policies that ended since): what the insurer is owed
        List<InsurancePolicy> due = policyRepository.findByTenantIdAndInsurerIdAndRemittanceIdIsNullAndStatusIn(tenantId, i.getId(),
                EnumSet.of(InsurancePolicy.Status.ACTIVE, InsurancePolicy.Status.CLAIMED, InsurancePolicy.Status.EXPIRED, InsurancePolicy.Status.LAPSED));
        if (due.isEmpty()) throw new AfriException("No registered policy's premium is waiting to be remitted", ResponseEnum.VALIDATION_ERROR);
        PremiumRemittance r = new PremiumRemittance();
        r.setTenantId(tenantId);
        r.setInsurerId(i.getId());
        r.setRemittanceNo(DocumentNumbers.next("PRM", no -> remittanceRepository.existsByTenantIdAndRemittanceNo(tenantId, no)));
        r.setPolicies(due.size());
        r.setAmount(due.stream().map(InsurancePolicy::getPremium).reduce(BigDecimal.ZERO, BigDecimal::add));
        r.setCurrency(due.get(0).getCurrency());
        r.setPreparedBy(ctx.userId());
        r.setCreatedBy(ctx.userId());
        r = remittanceRepository.save(r);
        for (InsurancePolicy p : due) p.setRemittanceId(r.getId());
        policyRepository.saveAll(due);
        return r;
    }

    @Transactional
    public PremiumRemittance payRemittance(UUID id, String bankReference, AuthContext ctx) {
        PremiumRemittance r = remittanceRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Remittance not found", ResponseEnum.NOT_FOUND));
        if (r.getStatus() != PremiumRemittance.Status.PREPARED) throw new AfriException("The remittance is " + r.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(r.getPreparedBy(), ctx.userId());
        if (blank(bankReference)) throw new AfriException("Give the transfer reference of the payment to the insurer", ResponseEnum.VALIDATION_ERROR);
        Insurer i = insurerRepository.findById(r.getInsurerId()).orElseThrow();
        String bank = loanBook.channel(r.getTenantId(), i.getBranchId(), Channel.BANK, ctx.userId(), false, r.getAmount(), r.getCurrency()).accountCode();
        r.setJournalEntryId(postingService.post(new PostingService.Posting(r.getTenantId(), "PREMIUMS_REMITTED:" + r.getId(), "INSURANCE_PREMIUMS_REMITTED", LocalDate.now(),
                "Premiums " + r.getRemittanceNo() + " to " + i.getName() + " (" + bankReference.trim() + ")", r.getCurrency(),
                List.of(PostingService.Line.debit(LoanBook.INSURANCE_PAYABLE, i.getBranchId(), r.getAmount()), PostingService.Line.credit(bank, i.getBranchId(), r.getAmount())),
                ctx.userId())).getId());
        r.setStatus(PremiumRemittance.Status.PAID);
        r.setPaidBy(ctx.userId());
        r.setPaidAt(LocalDateTime.now());
        r.setBankReference(bankReference.trim());
        return remittanceRepository.save(r);
    }

    // ---------------------------------------------------------------- claims

    @Transactional
    public InsuranceClaim fileClaim(ClaimRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.policyId() == null || r.claimType() == null || r.eventDate() == null || blank(r.description()) || r.fileIds() == null || r.fileIds().isEmpty()) {
            throw new AfriException("Give the policy, the kind of claim, the date of the event, what happened and the supporting documents", ResponseEnum.VALIDATION_ERROR);
        }
        InsurancePolicy p = policy(r.policyId(), ctx);
        if (p.getStatus() != InsurancePolicy.Status.ACTIVE) throw new AfriException("The policy is " + p.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r.eventDate().isBefore(p.getStartDate()) || r.eventDate().isAfter(p.getEndDate()) || r.eventDate().isAfter(LocalDate.now())) {
            throw new AfriException("The event must fall within the cover, " + p.getStartDate() + " to " + p.getEndDate(), ResponseEnum.VALIDATION_ERROR);
        }
        if (claimRepository.existsByPolicyIdAndStatusIn(p.getId(), EnumSet.of(InsuranceClaim.Status.FILED, InsuranceClaim.Status.APPROVED, InsuranceClaim.Status.PAID))) {
            throw new AfriException("A claim on this policy is already open or paid", ResponseEnum.VALIDATION_ERROR);
        }
        for (UUID f : r.fileIds()) requireFile(tenantId, f);
        InsuranceClaim c = new InsuranceClaim();
        c.setTenantId(tenantId);
        c.setClaimNo(DocumentNumbers.next("CLM", no -> claimRepository.existsByTenantIdAndClaimNo(tenantId, no)));
        c.setPolicyId(p.getId());
        c.setClaimType(r.claimType());
        c.setEventDate(r.eventDate());
        c.setDescription(r.description().trim());
        c.setFileIds(String.join(",", r.fileIds().stream().map(UUID::toString).toList()));
        c.setBeneficiaryAccountId(r.beneficiaryAccountId());
        c.setFiledBy(ctx.userId());
        c.setCreatedBy(ctx.userId());
        return claimRepository.save(c);
    }

    /** The insurer's decision, recorded with its reference (by someone other than who filed the claim). */
    @Transactional
    public InsuranceClaim decide(UUID claimId, boolean approve, BigDecimal amount, String insurerReference, String reason, AuthContext ctx) {
        InsuranceClaim c = claim(claimId, ctx);
        if (c.getStatus() != InsuranceClaim.Status.FILED) throw new AfriException("The claim is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(c.getFiledBy(), ctx.userId());
        if (blank(insurerReference)) throw new AfriException("Give the insurer's reference for its decision", ResponseEnum.VALIDATION_ERROR);
        InsurancePolicy p = policyRepository.findById(c.getPolicyId()).orElseThrow();
        if (approve && (amount == null || amount.signum() <= 0 || amount.compareTo(p.getSumInsured()) > 0)) {
            throw new AfriException("The approved amount is above zero and at most the sum insured of " + p.getSumInsured().toPlainString(), ResponseEnum.VALIDATION_ERROR);
        }
        if (!approve && blank(reason)) throw new AfriException("Give the insurer's reason", ResponseEnum.VALIDATION_ERROR);
        c.setStatus(approve ? InsuranceClaim.Status.APPROVED : InsuranceClaim.Status.REJECTED);
        c.setApprovedAmount(approve ? amount : null);
        c.setInsurerReference(insurerReference.trim());
        c.setDecisionReason(blank(reason) ? null : reason.trim());
        c.setDecidedBy(ctx.userId());
        c.setDecidedAt(LocalDateTime.now());
        return claimRepository.save(c);
    }

    /** The insurer paid: the loan first (a written-off loan as a recovery), the rest to the beneficiary's account. */
    @Transactional
    public InsuranceClaim receivePayout(UUID claimId, String paymentReference, AuthContext ctx) {
        InsuranceClaim c = claim(claimId, ctx);
        if (c.getStatus() != InsuranceClaim.Status.APPROVED) throw new AfriException("The claim is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (blank(paymentReference)) throw new AfriException("Give the insurer's payment reference", ResponseEnum.VALIDATION_ERROR);
        InsurancePolicy p = policyRepository.findById(c.getPolicyId()).orElseThrow();
        String status = String.valueOf(entityManager.createQuery("select l.status from Loan l where l.id = :id", Object.class).setParameter("id", p.getLoanId()).getSingleResult());
        BigDecimal owed = "ACTIVE".equals(status) ? owed(p.getLoanId()) : "WRITTEN_OFF".equals(status) ? writtenOffBalance(p.getLoanId()) : BigDecimal.ZERO;
        BigDecimal toLoan = c.getApprovedAmount().min(owed), surplus = c.getApprovedAmount().subtract(toLoan);
        if (surplus.signum() > 0 && c.getBeneficiaryAccountId() == null) {
            throw new AfriException("The payout exceeds the loan by " + surplus.toPlainString() + ": give the beneficiary's savings account on the claim first", ResponseEnum.VALIDATION_ERROR);
        }
        RepaymentRequest repay = new RepaymentRequest(toLoan, Channel.BANK, paymentReference.trim(), "Insurance claim " + c.getClaimNo() + " (" + p.getCoverType() + ")");
        if (toLoan.signum() > 0) {
            if ("WRITTEN_OFF".equals(status)) writeOffService.recover(p.getLoanId(), repay, "CLAIM:" + c.getId(), ctx);
            else loanService.repay(p.getLoanId(), repay, "CLAIM:" + c.getId(), ctx);
        }
        if (surplus.signum() > 0) {
            savingsService.deposit(c.getBeneficiaryAccountId(), new TransactionRequest(surplus, tz.com.microfinace.savings.entities.Channel.BANK, paymentReference.trim(),
                    "Insurance claim " + c.getClaimNo() + ": balance after the loan", null, null, null, null), "CLAIM_SURPLUS:" + c.getId(), ctx);
        }
        c.setAppliedToLoan(toLoan);
        c.setPaidToBeneficiary(surplus);
        c.setPaymentReference(paymentReference.trim());
        c.setPaidBy(ctx.userId());
        c.setStatus(InsuranceClaim.Status.PAID);
        p.setStatus(InsurancePolicy.Status.CLAIMED);
        policyRepository.save(p);
        return claimRepository.save(c);
    }

    @Transactional(readOnly = true)
    public List<InsuranceClaim> claims(AuthContext ctx) {
        return claimRepository.findTop200ByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    // ---------------------------------------------------------------- reconciliation: premiums payable

    @Override
    public String name() {
        return "Insurance premiums payable";
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (InsurancePolicy p : policyRepository.findByTenantIdAndRemittanceIdIsNull(tenantId)) out.merge(LoanBook.INSURANCE_PAYABLE + "|" + p.getCurrency(), p.getPremium(), BigDecimal::add);
        for (PremiumRemittance r : remittanceRepository.findByTenantIdAndStatus(tenantId, PremiumRemittance.Status.PREPARED)) {
            out.merge(LoanBook.INSURANCE_PAYABLE + "|" + r.getCurrency(), r.getAmount(), BigDecimal::add);
        }
        return out;
    }

    @Override
    public boolean debitNormal() {
        return false;
    }

    // ---------------------------------------------------------------- helpers

    private InsurancePolicy activate(InsurancePolicy p, String insurerPolicyNo) {
        p.setInsurerPolicyNo(insurerPolicyNo);
        p.setStatus(InsurancePolicy.Status.ACTIVE);
        return policyRepository.save(p);
    }

    private String registerByApi(Insurer i, InsurancePolicy p) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("policyRef", p.getPolicyRef());
        body.put("cover", p.getCoverType());
        body.put("loanNo", p.getLoanNo());
        body.put("sumInsured", p.getSumInsured());
        body.put("premium", p.getPremium());
        body.put("currency", p.getCurrency());
        body.put("startDate", p.getStartDate().toString());
        body.put("endDate", p.getEndDate().toString());
        try {
            HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(i.getApiUrl() + "/policies")).timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) {
                log.warn("INSURANCE_REGISTRATION {} refused by {}: HTTP {}", p.getPolicyRef(), i.getName(), res.statusCode());
                return null;
            }
            Object no = JSON.readValue(res.body(), Map.class).get("policyNo");
            return no == null ? null : no.toString();
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("INSURANCE_REGISTRATION {} with {} failed: {}; it stays pending", p.getPolicyRef(), i.getName(), e.getMessage());
            return null;
        }
    }

    /** Credit life and loan protection end with the loan. */
    private void endCreditCover(UUID loanId) {
        for (InsurancePolicy p : policyRepository.findByLoanId(loanId)) {
            if (p.getStatus() == InsurancePolicy.Status.ACTIVE
                    && (p.getCoverType() == InsuranceCover.CoverType.CREDIT_LIFE || p.getCoverType() == InsuranceCover.CoverType.LOAN_PROTECTION)) {
                p.setStatus(InsurancePolicy.Status.EXPIRED);
                p.setEndDate(LocalDate.now());
                policyRepository.save(p);
            }
        }
    }

    private BigDecimal owed(UUID loanId) {
        BigDecimal v = entityManager.createQuery("select coalesce(sum(i.principalDue - i.principalPaid + i.interestDue - i.interestPaid + i.feeDue - i.feePaid"
                + " + i.penaltyDue - i.penaltyPaid), 0) from LoanInstalment i where i.loanId = :id", BigDecimal.class).setParameter("id", loanId).getSingleResult();
        return v == null ? BigDecimal.ZERO : v;
    }

    /** What a written-off loan still owes: written off less recovered. */
    private BigDecimal writtenOffBalance(UUID loanId) {
        BigDecimal v = entityManager.createQuery("select coalesce(sum(w.amountPrincipal + w.amountInterest + coalesce(w.amountPenalties, 0) - coalesce(w.recoveredAmount, 0)), 0)"
                + " from LoanWriteOff w where w.loanId = :id", BigDecimal.class).setParameter("id", loanId).getSingleResult();
        return v == null ? BigDecimal.ZERO : v.max(BigDecimal.ZERO);
    }

    private InsurancePolicy policy(UUID id, AuthContext ctx) {
        return policyRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Policy not found", ResponseEnum.NOT_FOUND));
    }

    private InsuranceClaim claim(UUID id, AuthContext ctx) {
        return claimRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Claim not found", ResponseEnum.NOT_FOUND));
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
