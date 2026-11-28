package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.compliance.services.TransactionMonitor;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldOps.services.CommitteeDirectory;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.kyc.services.KycService;
import tz.com.microfinace.loans.dto.*;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.*;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.*;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.product.services.ProductEligibility;
import tz.com.microfinace.product.services.ScheduleCalculator;
import tz.com.microfinace.savings.services.SavingsDirectory;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static tz.com.microfinace.loans.services.LoanBook.HUNDRED;
import static tz.com.microfinace.loans.services.LoanBook.round;

@Service
@Slf4j
@RequiredArgsConstructor
public class LoanApplicationServiceImpl implements LoanApplicationService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private DisbursementFraudCheck fraudCheck;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private ValueChainGate valueChainGate;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private IslamicFinanceGate islamicGate;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private PayrollGate payrollGate;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private CollateralGate collateralGate;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private ApprovalMatrix approvalMatrix;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DueDates dueDates;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.common.PlanAllowance planAllowance;

    static final Set<ApplicationStatus> OPEN = EnumSet.of(ApplicationStatus.DRAFT, ApplicationStatus.SUBMITTED, ApplicationStatus.RECOMMENDED,
            ApplicationStatus.APPROVED, ApplicationStatus.ACCEPTED, ApplicationStatus.DISBURSEMENT_PENDING);

    private final LoanApplicationRepository applicationRepository;
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanTransactionRepository transactionRepository;
    private final LoanBook book;
    private final LoanQueries queries;
    private final ProductCatalog productCatalog;
    private final CustomerService customerService;
    private final KycService kycService;
    private final SavingsDirectory savingsDirectory;
    private final CommitteeDirectory committeeDirectory;
    private final OrgUnitDirectory orgUnitDirectory;
    private final FileService fileService;
    private final ApplicationEventPublisher eventPublisher;
    private final OfferSignatures offerSignatures;
    private final TransactionMonitor monitor;
    private final DebtBurden debtBurden;
    private final ApplicationScoring scoring;
    private final LoanService loanService;
    private final tz.com.microfinace.accounting.services.GlAccountDirectory glAccounts;
    private final tz.com.microfinace.loans.repositories.LendingRulesRepository rulesRepository;
    @org.springframework.beans.factory.annotation.Value("${loans.guarantor.exposure-multiple:3}")
    private int exposureMultiple = 3;
    /** Rail payouts (BP-58); lazy because the payment package reads applications back; absent in unit tests. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private PayoutGate payoutGate;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.payments.services.MobilePayouts mobilePayouts;

    // ---------------------------------------------------------------- drafts

    @Override
    @Transactional(readOnly = true)
    public Page<ApplicationResponse> search(ApplicationStatus status, UUID customerId, UUID branchId, Pageable pageable, AuthContext ctx) {
        return applicationRepository.search(requireTenant(ctx), status, customerId, branchId, pageable).map(a -> response(a, null, null));
    }

    @Override
    @Transactional(readOnly = true)
    public ApplicationResponse get(UUID applicationId, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        VersionResponse v = productCatalog.getVersion(a.getTenantId(), a.getProductVersionId());
        return response(a, v, a.getStatus() == ApplicationStatus.DRAFT ? checks(a, v, ctx) : null);
    }

    @Override
    @Transactional
    public ApplicationResponse create(ApplicationRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LoanApplication a = new LoanApplication();
        a.setTenantId(tenantId);
        a.setApplicationNo(DocumentNumbers.next("LA", no -> applicationRepository.existsByTenantIdAndApplicationNo(tenantId, no)));
        a.setStatus(ApplicationStatus.DRAFT);
        a.setOfficerId(ctx.userId());
        a.setCreatedBy(ctx.userId());
        VersionResponse v = apply(a, r, ctx);
        a = applicationRepository.save(a);
        log.info("Loan application {} drafted by {}", a.getApplicationNo(), ctx.userId());
        return response(a, v, checks(a, v, ctx));
    }

    @Override
    @Transactional
    public ApplicationResponse update(UUID applicationId, ApplicationRequest r, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        requireStatus(a, ApplicationStatus.DRAFT);
        if (!a.getCustomerId().equals(r.getCustomerId())) {
            throw new AfriException("The customer of an application cannot change; start a new one", ResponseEnum.VALIDATION_ERROR);
        }
        VersionResponse v = apply(a, r, ctx);
        if (a.getOfficerId() == null) a.setOfficerId(ctx.userId()); // a partner's draft goes to the officer who takes it up
        a.setUpdatedBy(ctx.userId());
        return response(applicationRepository.save(a), v, checks(a, v, ctx));
    }

    @Override
    @Transactional
    public ApplicationResponse submit(UUID applicationId, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        requireStatus(a, ApplicationStatus.DRAFT);
        VersionResponse v = sellable(a);
        List<String> open = checks(a, v, ctx, "SUBMIT");
        if (!open.isEmpty()) {
            throw new AfriException("The application cannot be submitted: " + String.join("; ", open), ResponseEnum.VALIDATION_ERROR);
        }
        a.setStatus(ApplicationStatus.SUBMITTED);
        a.setSubmittedAt(LocalDateTime.now());
        if (v.getLoanTerms() != null && Boolean.TRUE.equals(v.getLoanTerms().getFieldVerificationRequired())) a.setFieldVerification(FieldVerificationService.PENDING);
        log.info("Loan application {} submitted", a.getApplicationNo());
        a = applicationRepository.save(a);
        // credit scoring (BP-18): an automated decline or recommendation, or a person reviews it
        ApplicationScoring.Outcome scored = scoring.assess(scoringInput(a, v, ctx.userId()), ctx.userId());
        switch (scored.decision()) {
            case AUTO_REJECT -> {
                a.setStatus(ApplicationStatus.REJECTED);
                a.setDecidedAt(LocalDateTime.now());
                a.setDecisionComment(truncate("Declined automatically: score " + scored.score() + ", " + scored.decisionRule()
                        + (scored.reasons().isEmpty() ? "" : "; " + String.join("; ", scored.reasons()))));
                eventPublisher.publishEvent(new LoanEvent(LoanEvent.Type.LOAN_REJECTED, a.getTenantId(), a.getId(), a.getApplicationNo(), a.getCustomerId(),
                        a.getAmount(), ctx.userId()));
            }
            case AUTO_APPROVE -> {
                a.setStatus(ApplicationStatus.RECOMMENDED); // the system recommends; an approver still decides
                a.setRecommended(true);
                a.setCreditMemo(truncate("System recommendation: score " + scored.score() + ", band " + scored.band() + " (" + scored.decisionRule() + ")"));
            }
            case REVIEW -> { }
        }
        return response(applicationRepository.save(a), v, null);
    }

    @Override
    @Transactional
    public ApplicationScoring.Outcome rescore(UUID applicationId, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        if (a.getStatus() == ApplicationStatus.DRAFT) throw new AfriException("Submit the application first", ResponseEnum.VALIDATION_ERROR);
        return scoring.assess(scoringInput(a, productCatalog.getVersion(a.getTenantId(), a.getProductVersionId()), ctx.userId()), ctx.userId());
    }

    /** An automated decline overturned on review (BP-63): back for the analyst and the approver. */
    @org.springframework.context.event.EventListener
    @Transactional
    public void on(ScoringReviewOverridden e) {
        applicationRepository.findById(e.applicationId()).filter(a -> a.getTenantId().equals(e.tenantId()) && a.getStatus() == ApplicationStatus.REJECTED)
                .ifPresent(a -> {
                    a.setStatus(ApplicationStatus.SUBMITTED);
                    a.setDecidedAt(null);
                    a.setDecisionComment(truncate("Automated decline overturned on review: " + e.reason()));
                    applicationRepository.save(a);
                    log.info("Application {} reopened after a scoring review", a.getApplicationNo());
                });
    }

    /** What loans knows about the customer and the application, for scoring. */
    private ApplicationScoring.Input scoringInput(LoanApplication a, VersionResponse v, UUID actorId) {
        List<Loan> previous = new ArrayList<>(loanRepository.findByTenantIdAndCustomerIdAndStatus(a.getTenantId(), a.getCustomerId(), LoanStatus.ACTIVE));
        List<Loan> closed = loanRepository.findByTenantIdAndCustomerIdAndStatus(a.getTenantId(), a.getCustomerId(), LoanStatus.CLOSED);
        previous.addAll(closed);
        int repaid = (int) closed.stream().filter(l -> l.getCloseReason() == CloseReason.PAID_OFF || l.getCloseReason() == CloseReason.EARLY_SETTLED).count();
        Integer worst = previous.isEmpty() ? null : previous.stream().mapToInt(Loan::getDpd).max().orElse(0);
        BigDecimal collateral = a.getCollateral().stream().map(c -> Optional.ofNullable(c.getForcedSaleValue()).orElse(BigDecimal.ZERO)).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (collateralGate != null && a.getId() != null) collateral = collateral.add(collateralGate.cover(a.getTenantId(), a.getId(), a.getAmount()).value());
        int guarantors = (int) a.getGuarantors().stream().filter(g -> Boolean.TRUE.equals(g.getAccepted())).count();
        BigDecimal monthly = a.getInstalmentAmount() == null ? null : a.getInstalmentAmount().multiply(BigDecimal.valueOf(a.getFrequency().periodsPerYear()))
                .divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP);
        DebtBurden.Result burden = a.getMonthlyIncome() == null ? null : debtBurden.assess(a, false, actorId);
        return new ApplicationScoring.Input(a.getTenantId(), a.getId(), a.getApplicationNo(), a.getCustomerId(), a.getProductId(), a.getAmount(), a.getCurrency(),
                a.getRate(), a.getTenure(), a.getFrequency().periodsPerYear(), monthly, a.getMonthlyIncome(), a.getMonthlyExpenses(), a.getOtherDebtInstalments(),
                (int) loanRepository.countByTenantIdAndCustomerId(a.getTenantId(), a.getCustomerId()) + 1, repaid, worst,
                savingsDirectory.totalBalance(a.getTenantId(), a.getCustomerId(), a.getCurrency()), collateral, guarantors,
                v.getLoanTerms() == null || v.getLoanTerms().getMaxAmount() == null ? a.getAmount() : v.getLoanTerms().getMaxAmount(),
                book.settings(a.getTenantId()).getMaxInstalmentToIncomePercent(), debtBurden.settings(a.getTenantId()).getMaxDebtServicePercent(), burden);
    }

    private static String truncate(String s) {
        return s.length() > 1000 ? s.substring(0, 997) + "..." : s;
    }

    // ---------------------------------------------------------------- decision

    @Override
    @Transactional
    public ApplicationResponse recommend(UUID applicationId, RecommendationRequest r, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        requireStatus(a, ApplicationStatus.SUBMITTED);
        AccessChangeRequest.requireDifferent(a.getCreatedBy(), ctx.userId());
        if (FieldVerificationService.PENDING.equals(a.getFieldVerification())) {
            throw new AfriException("The field verification visit is not reported yet", ResponseEnum.VALIDATION_ERROR);
        }
        a.setRecommendedBy(ctx.userId());
        a.setRecommended(r.getRecommended());
        a.setCreditMemo(r.getCreditMemo().trim());
        if (approvalMatrix != null) approvalMatrix.startClock(a); // who decides and by when (BP-20)
        a.setStatus(ApplicationStatus.RECOMMENDED);
        return response(applicationRepository.save(a), null, null);
    }

    @Override
    @Transactional
    public ApplicationResponse approve(UUID applicationId, String comment, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        requireStatus(a, ApplicationStatus.RECOMMENDED);
        requireIndependent(a, ctx);
        VersionResponse v = sellable(a);
        List<String> open = checks(a, v, ctx, "APPROVE"); // circumstances may have changed since submission
        if (!open.isEmpty()) {
            throw new AfriException("The application no longer passes its checks: " + String.join("; ", open), ResponseEnum.VALIDATION_ERROR);
        }
        Optional<CommitteeDirectory.CommitteeView> committee = committeeDecides(a);
        if (committee.isPresent()) {
            vote(a, committee.get(), true, comment, ctx);
            long approvals = a.getVotes().stream().filter(ApprovalVote::isApprove).count();
            if (approvals < committee.get().quorum()) {
                log.info("Application {}: {} of {} committee approvals", a.getApplicationNo(), approvals, committee.get().quorum());
                return response(applicationRepository.save(a), v, null);
            }
        }
        scoring.humanDecision(a.getTenantId(), a.getId(), true, comment, ctx.userId()); // against the system: a reason is needed
        a.setProductVersionId(v.getId()); // the terms are fixed from approval on
        a.setStatus(ApplicationStatus.APPROVED);
        a.setDecidedBy(ctx.userId());
        a.setDecidedAt(LocalDateTime.now());
        a.setDecisionComment(blankToNull(comment));
        a.setOfferExpiresOn(LocalDate.now().plusDays(book.settings(a.getTenantId()).getOfferValidityDays()));
        log.info("Loan application {} approved by {}", a.getApplicationNo(), ctx.userId());
        eventPublisher.publishEvent(new LoanEvent(LoanEvent.Type.LOAN_APPROVED, a.getTenantId(), a.getId(), a.getApplicationNo(), a.getCustomerId(),
                a.getAmount(), ctx.userId()));
        return response(applicationRepository.save(a), v, null);
    }

    @Override
    @Transactional
    public ApplicationResponse reject(UUID applicationId, String comment, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        requireStatus(a, ApplicationStatus.RECOMMENDED);
        requireIndependent(a, ctx);
        if (comment == null || comment.isBlank()) {
            throw new AfriException("Give the reason for rejecting", ResponseEnum.VALIDATION_ERROR);
        }
        Optional<CommitteeDirectory.CommitteeView> committee = committeeDecides(a);
        if (committee.isPresent()) {
            vote(a, committee.get(), false, comment, ctx);
            long rejections = a.getVotes().stream().filter(x -> !x.isApprove()).count();
            if (committee.get().memberUserIds().size() - rejections >= committee.get().quorum()) {
                return response(applicationRepository.save(a), null, null); // the quorum can still approve
            }
        }
        scoring.humanDecision(a.getTenantId(), a.getId(), false, comment, ctx.userId());
        a.setStatus(ApplicationStatus.REJECTED);
        a.setDecidedBy(ctx.userId());
        a.setDecidedAt(LocalDateTime.now());
        a.setDecisionComment(comment.trim());
        eventPublisher.publishEvent(new LoanEvent(LoanEvent.Type.LOAN_REJECTED, a.getTenantId(), a.getId(), a.getApplicationNo(), a.getCustomerId(),
                a.getAmount(), ctx.userId()));
        return response(applicationRepository.save(a), null, null);
    }

    @Override
    @Transactional
    public ApplicationResponse returnForChanges(UUID applicationId, String comment, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        if (a.getStatus() != ApplicationStatus.SUBMITTED && a.getStatus() != ApplicationStatus.RECOMMENDED) {
            throw new AfriException("Only a submitted or recommended application can be returned", ResponseEnum.VALIDATION_ERROR);
        }
        AccessChangeRequest.requireDifferent(a.getCreatedBy(), ctx.userId());
        if (comment == null || comment.isBlank()) {
            throw new AfriException("Say what the loan officer should add or change", ResponseEnum.VALIDATION_ERROR);
        }
        a.setStatus(ApplicationStatus.DRAFT);
        a.setRecommendedBy(null);
        a.setRecommended(null);
        a.getVotes().clear();
        a.setDecisionComment("Returned: " + comment.trim());
        return response(applicationRepository.save(a), null, null);
    }

    @Override
    @Transactional
    public ApplicationResponse accept(UUID applicationId, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        requireStatus(a, ApplicationStatus.APPROVED);
        // Acceptance is the customer's signature on the offer (BP-21), by OTP or a scanned wet signature
        if (!offerSignatures.isSigned(a.getTenantId(), a.getId())) {
            throw new AfriException("The customer has not signed the offer yet: issue it and sign by OTP or upload the signed copy (/api/loan-offers)",
                    ResponseEnum.VALIDATION_ERROR);
        }
        if (LocalDate.now().isAfter(a.getOfferExpiresOn())) {
            a.setStatus(ApplicationStatus.EXPIRED);
            applicationRepository.save(a);
            throw new AfriException("The offer expired on " + a.getOfferExpiresOn(), ResponseEnum.VALIDATION_ERROR);
        }
        a.setStatus(ApplicationStatus.ACCEPTED);
        a.setAcceptedAt(LocalDateTime.now());
        return response(applicationRepository.save(a), null, null);
    }

    @Override
    @Transactional
    public ApplicationResponse cancel(UUID applicationId, String reason, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        if (!a.isOpen() || a.getStatus() == ApplicationStatus.DISBURSEMENT_PENDING) {
            throw new AfriException("The application is " + a.getStatus() + " and cannot be cancelled", ResponseEnum.VALIDATION_ERROR);
        }
        a.setStatus(ApplicationStatus.CANCELLED);
        a.setDecisionComment("Cancelled: " + reason.trim());
        return response(applicationRepository.save(a), null, null);
    }

    // ---------------------------------------------------------------- disbursement

    @Override
    @Transactional
    public ApplicationResponse requestDisbursement(UUID applicationId, DisbursementRequest r, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        requireStatus(a, ApplicationStatus.ACCEPTED);
        boolean systemPayout = r.getChannel() == Channel.MOBILE_MONEY && mobilePayouts != null && mobilePayouts.enabled();
        if (r.getChannel() != Channel.CASH && !systemPayout && (r.getReference() == null || r.getReference().isBlank())) {
            throw new AfriException("Give the " + r.getChannel() + " reference of the payout", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.getChannel() == Channel.SAVINGS_OFFSET || r.getChannel() == Channel.REFINANCE || r.getChannel() == Channel.GROUP_MEETING
                || r.getChannel() == Channel.FIELD_CASH || r.getChannel() == Channel.AGENT || r.getChannel() == Channel.REMITTANCE || r.getChannel() == Channel.MERCHANT) {
            throw new AfriException("A loan is paid out in cash, by bank, mobile money or a payment rail", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.getChannel() == Channel.RAIL) { // confirmation of payee first (BP-58)
            if (payoutGate == null) throw new AfriException("Payment rails are not set up", ResponseEnum.VALIDATION_ERROR);
            payoutGate.requireReady(a.getTenantId(), r.getReference().trim(), a.getId());
        }
        if (collateralGate != null) collateralGate.requirePerfected(a.getTenantId(), a.getId()); // liens registered before money leaves (BP-19)
        VersionResponse v = productCatalog.getVersion(a.getTenantId(), a.getProductVersionId());
        if (r.getChannel() == Channel.VALUE_CHAIN) { // paid to the input supplier against a confirmed delivery note (BP-70)
            if (valueChainGate == null) throw new AfriException("Value-chain finance is not set up", ResponseEnum.VALIDATION_ERROR);
            BigDecimal net = scheduleFor(a, v, LocalDate.now()).netDisbursed();
            if (net.compareTo(a.getAmount()) != 0) { // the supplier is owed the inputs' value in full: nothing can be taken from its payment
                throw new AfriException("This product takes " + a.getAmount().subtract(net).toPlainString() + " in fees from the payout; a value-chain loan is paid to the supplier "
                        + "in full, so charge the fees upfront or over the instalments", ResponseEnum.VALIDATION_ERROR);
            }
            valueChainGate.requireDelivery(a.getTenantId(), a.getId(), r.getReference().trim(), a.getAmount());
        }
        var islamicType = LoanBook.islamic(v);
        boolean murabaha = islamicType != null && islamicType.assetBased(); // Murabaha, Ijara, Musharakah
        if (murabaha != (r.getChannel() == Channel.ISLAMIC_ASSET)) { // BP-67: the customer receives the asset, not money
            throw new AfriException(murabaha ? "An asset-based Islamic contract is not paid out: deliver the asset the institution bought (channel ISLAMIC_ASSET, "
                    + "reference the contract number)" : "Only an asset-based Islamic product delivers an asset to the customer", ResponseEnum.VALIDATION_ERROR);
        }
        if (murabaha) requireMurabahaSale(a, v, r.getReference().trim());
        if (r.getChannel() == Channel.CASH) {
            // the requester pays the cash out of their till: check it is open and holds the money now
            book.channel(a.getTenantId(), a.getBranchId(), Channel.CASH, ctx.userId(), false,
                    scheduleFor(a, v, LocalDate.now()).netDisbursed().subtract(refinancePayoff(a, LocalDate.now())), a.getCurrency());
        }
        a.setDisbursementChannel(r.getChannel());
        a.setDisbursementReference(blankToNull(r.getReference()));
        a.setDisbursementRequestedBy(ctx.userId());
        a.setStatus(ApplicationStatus.DISBURSEMENT_PENDING);
        return response(applicationRepository.save(a), v, null);
    }

    @Override
    @Transactional(readOnly = true)
    public ScheduleCalculator.Schedule schedulePreview(UUID applicationId, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        return scheduleFor(a, productCatalog.getVersion(a.getTenantId(), a.getProductVersionId()), LocalDate.now());
    }

    @Override
    @Transactional
    public ApplicationResponse createForPartner(ApplicationRequest r, String clientId, String partnerReference, AuthContext ctx) {
        if (clientId == null || partnerReference == null || partnerReference.isBlank()) {
            throw new AfriException("Give the partner's reference for the application", ResponseEnum.VALIDATION_ERROR);
        }
        UUID tenantId = requireTenant(ctx);
        if (applicationRepository.findByTenantIdAndCustomerIdAndProductIdAndStatusIn(tenantId, r.getCustomerId(), r.getProductId(), OPEN).stream()
                .anyMatch(x -> clientId.equals(x.getPartnerClientId()) && partnerReference.trim().equals(x.getPartnerReference()))) {
            throw new AfriException("This partner reference was already submitted", ResponseEnum.VALIDATION_ERROR);
        }
        LoanApplication a = new LoanApplication();
        a.setTenantId(tenantId);
        a.setApplicationNo(DocumentNumbers.next("LA", no -> applicationRepository.existsByTenantIdAndApplicationNo(tenantId, no)));
        a.setStatus(ApplicationStatus.DRAFT); // staff take it from here: completed, submitted and decided as any other
        a.setPartnerClientId(clientId);
        a.setPartnerReference(partnerReference.trim());
        VersionResponse v = apply(a, r, ctx);
        List<String> terms = withinTerms(a, v);
        if (!terms.isEmpty()) throw new AfriException(String.join("; ", terms), ResponseEnum.VALIDATION_ERROR);
        a = applicationRepository.save(a);
        log.info("Loan application {} submitted by partner {} ({})", a.getApplicationNo(), clientId, partnerReference);
        return response(a, v, checks(a, v, ctx));
    }

    @Override
    @Transactional
    public LoanResponse instantLoan(InstantLoanRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.channel() != Channel.MERCHANT || r.reference() == null || r.reference().isBlank()) {
            throw new AfriException("An instant plan pays a merchant: give the checkout reference", ResponseEnum.VALIDATION_ERROR);
        }
        LoanApplication a = new LoanApplication();
        a.setTenantId(tenantId);
        a.setApplicationNo(DocumentNumbers.next("LA", no -> applicationRepository.existsByTenantIdAndApplicationNo(tenantId, no)));
        ApplicationRequest req = new ApplicationRequest(r.customerId(), r.productId(), null, r.amount(), r.tenure(), r.frequency(), null, r.purpose(),
                null, null, null, List.of(), List.of(), List.of());
        VersionResponse v = apply(a, req, ctx);
        LoanTerms t = v.getLoanTerms();
        if ((t.getGuarantorsRequired() != null && t.getGuarantorsRequired() > 0) || Boolean.TRUE.equals(t.getCollateralRequired())
                || (v.getRequiredDocuments() != null && !v.getRequiredDocuments().isEmpty())) {
            throw new AfriException(v.getProductName() + " needs guarantors, collateral or documents, so it cannot be granted at checkout", ResponseEnum.VALIDATION_ERROR);
        }
        // the checkout's own limit replaces income-based affordability; the rest of the pre-checks apply
        List<String> open = new ArrayList<>();
        CustomerProductView customer = customerService.getForProducts(tenantId, a.getCustomerId());
        if (!customer.isActive()) open.add("the customer is " + customer.status());
        List<String> unmet = ProductEligibility.unmet(customer, v, kycService.approvedTier(tenantId, a.getCustomerId()), LocalDate.now());
        if (!unmet.isEmpty()) open.add(v.getProductName() + " is only " + String.join(", ", unmet));
        open.addAll(withinTerms(a, v));
        loanRepository.findByTenantIdAndCustomerIdAndStatus(tenantId, a.getCustomerId(), LoanStatus.ACTIVE).stream().filter(l -> l.getDpd() > 0).findFirst()
                .ifPresent(l -> open.add("loan " + l.getLoanNo() + " is " + l.getDpd() + " days in arrears"));
        if (!open.isEmpty()) throw new AfriException("Not available: " + String.join("; ", open), ResponseEnum.VALIDATION_ERROR);
        if (scheduleFor(a, v, LocalDate.now()).netDisbursed().compareTo(a.getAmount()) != 0) {
            throw new AfriException(v.getProductName() + " takes fees from the payout; the merchant is owed the full price, so charge fees over the instalments",
                    ResponseEnum.VALIDATION_ERROR);
        }
        if (r.officerId() == null) throw new AfriException("Give the officer responsible for the plan", ResponseEnum.VALIDATION_ERROR);
        a.setOfficerId(r.officerId()); // the merchant's relationship officer looks after its plans
        a.setStatus(ApplicationStatus.ACCEPTED);
        a.setDecidedAt(LocalDateTime.now());
        a.setDecisionComment(truncate("Instant plan at checkout " + r.reference().trim() + ": within the customer's limit"));
        a.setAcceptedAt(LocalDateTime.now());
        a.setDisbursementChannel(Channel.MERCHANT);
        a.setDisbursementReference(r.reference().trim());
        a.setCreatedBy(ctx.userId());
        a = applicationRepository.save(a);
        glAccounts.ensureDefaultAccount(tenantId, LoanBook.MERCHANT_PAYABLE, ctx.userId()); // older charts
        return payOut(a, ctx);
    }

    /** The sale matches the contract: the asset is owned, nothing is taken from it in fees, cost and profit as agreed. */
    private void requireMurabahaSale(LoanApplication a, VersionResponse v, String contractNo) {
        if (islamicGate == null) throw new AfriException("Islamic finance is not set up", ResponseEnum.VALIDATION_ERROR);
        ScheduleCalculator.Schedule s = scheduleFor(a, v, LocalDate.now());
        if (s.netDisbursed().compareTo(a.getAmount()) != 0) { // the asset leaves the books at its cost, so nothing can be netted from it
            throw new AfriException("This product takes " + a.getAmount().subtract(s.netDisbursed()).toPlainString() + " in fees at disbursement; a Murabaha sells "
                    + "the asset at its cost, so charge fees over the instalments", ResponseEnum.VALIDATION_ERROR);
        }
        islamicGate.requireSaleReady(a.getTenantId(), a.getId(), contractNo, a.getAmount(), s.totalInterest());
    }

    @Override
    @Transactional
    public ApplicationResponse rejectDisbursement(UUID applicationId, String comment, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        requireStatus(a, ApplicationStatus.DISBURSEMENT_PENDING);
        AccessChangeRequest.requireDifferent(a.getDisbursementRequestedBy(), ctx.userId());
        a.setStatus(ApplicationStatus.ACCEPTED);
        a.setDisbursementChannel(null);
        a.setDisbursementRequestedBy(null);
        a.setDecisionComment("Disbursement sent back: " + (comment == null ? "" : comment.trim()));
        return response(applicationRepository.save(a), null, null);
    }

    @Override
    @Transactional
    public LoanResponse authoriseDisbursement(UUID applicationId, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        requireStatus(a, ApplicationStatus.DISBURSEMENT_PENDING);
        AccessChangeRequest.requireDifferent(a.getDisbursementRequestedBy(), ctx.userId());
        return payOut(a, ctx);
    }

    /** Screens the payout (customer, AML, fraud) and creates the loan, its schedule and journal (BP-22). */
    private LoanResponse payOut(LoanApplication a, AuthContext ctx) {
        BigDecimal principal = payoutPrincipal(a);
        CustomerProductView customer = customerService.getForProducts(a.getTenantId(), a.getCustomerId());
        if (!customer.isActive()) {
            throw new AfriException("The customer is " + customer.status() + "; the loan cannot be paid out", ResponseEnum.VALIDATION_ERROR);
        }
        // real-time AML (BP-61): before the money leaves; a held payout is authorised again once compliance releases it
        TransactionMonitor.Decision aml = monitor.check(new TransactionMonitor.Check(a.getTenantId(), a.getCustomerId(), "LOAN_DISBURSEMENT:" + a.getId(),
                "LOAN_DISBURSEMENT", true, a.getDisbursementChannel() == null ? "OTHER" : a.getDisbursementChannel().name(), principal, a.getCurrency(),
                a.getApplicationNo(), null, null, null, ctx.userId()));
        if (aml.blocked()) {
            throw new AfriException("The payout cannot be made; refer the application to compliance", ResponseEnum.VALIDATION_ERROR);
        }
        if (aml.held()) {
            throw new AfriException("The payout is held for compliance review; authorise it again once it is released", ResponseEnum.VALIDATION_ERROR);
        }
        // ghost-loan checks (BP-39): an open fraud case, or insider signals strong enough to open one, freeze the payout
        String frozen = fraudCheck == null ? null : fraudCheck.check(a.getTenantId(), a.getId(), a.getApplicationNo(), a.getCustomerId(), a.getOfficerId(),
                a.getDecidedBy(), ctx.userId(), principal, a.getCurrency());
        if (frozen != null) throw new AfriException(frozen, ResponseEnum.VALIDATION_ERROR);
        VersionResponse v = productCatalog.getVersion(a.getTenantId(), a.getProductVersionId());
        LocalDate today = LocalDate.now();
        ScheduleCalculator.Schedule s = scheduleFor(a, v, today);
        // a top-up (BP-25): the new loan first pays off the one it refinances; only the rest is paid out
        BigDecimal payoff = refinancePayoff(a, today);
        if (payoff.signum() > 0 && payoff.compareTo(s.netDisbursed()) >= 0) {
            throw new AfriException("The top-up's net amount (" + s.netDisbursed().toPlainString() + ") does not cover the payoff of the loan it refinances ("
                    + payoff.toPlainString() + ")", ResponseEnum.VALIDATION_ERROR);
        }

        Loan loan = new Loan();
        loan.setTenantId(a.getTenantId());
        loan.setLoanNo(DocumentNumbers.next("LN", no -> loanRepository.existsByTenantIdAndLoanNo(a.getTenantId(), no)));
        loan.setApplicationId(a.getId());
        if (planAllowance != null) planAllowance.requireRoom(a.getTenantId(), tz.com.microfinace.common.PlanAllowance.Resource.ACTIVE_LOANS, 1); // BP-02
        loan.setCustomerId(a.getCustomerId());
        loan.setProductId(a.getProductId());
        loan.setProductVersionId(a.getProductVersionId());
        loan.setBranchId(a.getBranchId());
        loan.setOfficerId(a.getOfficerId());
        loan.setCurrency(a.getCurrency());
        loan.setPrincipal(principal);
        loan.setRate(a.getRate());
        loan.setInterestMethod(v.getLoanTerms().getInterestMethod());
        loan.setFrequency(a.getFrequency());
        loan.setTenure(a.getTenure());
        loan.setApr(s.apr());
        loan.setDisbursedOn(today);
        loan.setMaturityDate(s.lines().get(s.lines().size() - 1).dueDate());
        loan.setStatus(LoanStatus.ACTIVE);
        loan.setLoanCycle((int) loanRepository.countByTenantIdAndCustomerId(a.getTenantId(), a.getCustomerId()) + 1);
        loan.setLastProcessedDate(today);
        loan.setGroupId(a.getGroupId());
        int coolingOff = rulesRepository.findByTenantId(a.getTenantId()).map(r -> r.getCoolingOffDays()).orElse(0);
        if (coolingOff > 0) loan.setCoolingOffUntil(today.plusDays(coolingOff)); // BP-65
        loan.setCreatedBy(ctx.userId());
        loan = loanRepository.save(loan);
        List<LoanInstalment> rows = new ArrayList<>();
        for (ScheduleCalculator.Line line : s.lines()) {
            LoanInstalment i = new LoanInstalment();
            i.setLoanId(loan.getId());
            i.setNumber(line.number());
            i.setDueDate(line.dueDate());
            i.setPrincipalDue(line.principal());
            i.setInterestDue(line.interest());
            i.setFeeDue(line.fees());
            i.setStatus(InstalmentStatus.PENDING);
            rows.add(instalmentRepository.save(i));
        }

        // Dr loan portfolio; Cr channel (net paid out); Cr fee income and tax for fees taken at disbursement
        // and, for a top-up, Cr refinance clearing for the payoff, which the old loan's settlement clears
        BigDecimal net = s.netDisbursed().subtract(payoff);
        if (a.getDisbursementChannel() == Channel.RAIL) glAccounts.ensureDefaultAccount(a.getTenantId(), LoanBook.OUTBOUND_CLEARING, ctx.userId()); // older charts
        if (a.getDisbursementChannel() == Channel.VALUE_CHAIN) glAccounts.ensureDefaultAccount(a.getTenantId(), LoanBook.SUPPLIER_PAYABLE, ctx.userId());
        if (a.getDisbursementChannel() == Channel.ISLAMIC_ASSET) {
            requireMurabahaSale(a, v, a.getDisbursementReference()); // still owned and unchanged since the request
            glAccounts.ensureDefaultAccount(a.getTenantId(), LoanBook.MURABAHA_ASSETS, ctx.userId());
        }
        LoanBook.ChannelLeg leg = book.channel(a.getTenantId(), a.getBranchId(), a.getDisbursementChannel(), a.getDisbursementRequestedBy(), false, net,
                a.getCurrency());
        List<PostingService.Line> lines = new ArrayList<>();
        lines.add(book.debit(loan, book.gl(v, GlRole.LOAN_PORTFOLIO), principal));
        lines.add(book.channelLine(loan, leg, net, false));
        if (payoff.signum() > 0) {
            glAccounts.ensureDefaultAccount(a.getTenantId(), LoanBook.REFINANCE_CLEARING, ctx.userId());
            lines.add(book.credit(loan, LoanBook.REFINANCE_CLEARING, payoff));
        }
        BigDecimal feeBase = BigDecimal.ZERO, feeTax = BigDecimal.ZERO, deferred = BigDecimal.ZERO, taxedBase = BigDecimal.ZERO, premium = BigDecimal.ZERO;
        java.util.Set<String> eirFees = Optional.ofNullable(v.getFees()).orElse(List.of()).stream()
                .filter(f -> Boolean.TRUE.equals(f.getEirIncluded())).map(ProductFee::getCode).collect(java.util.stream.Collectors.toSet());
        java.util.Set<String> insuranceFees = Optional.ofNullable(v.getFees()).orElse(List.of()).stream()
                .filter(f -> f.getType() == FeeType.INSURANCE).map(ProductFee::getCode).collect(java.util.stream.Collectors.toSet());
        for (ScheduleCalculator.FeeCharge c : s.feeCharges()) {
            if (c.chargeTime() == FeeChargeTime.UPFRONT || c.chargeTime() == FeeChargeTime.DEDUCTED_AT_DISBURSEMENT) {
                // fees that are part of the yield are deferred and released at the effective interest rate (BP-55)
                // an insurance premium is the insurer's, not income: held as premium payable until remitted (BP-45)
                if (insuranceFees.contains(c.code())) premium = premium.add(c.base());
                else if (eirFees.contains(c.code())) deferred = deferred.add(c.base());
                else feeBase = feeBase.add(c.base());
                feeTax = feeTax.add(c.tax());
                if (c.tax().signum() > 0) taxedBase = taxedBase.add(c.base());
            }
        }
        if (feeBase.signum() > 0) lines.add(book.credit(loan, book.gl(v, GlRole.FEE_INCOME), feeBase));
        if (premium.signum() > 0) {
            glAccounts.ensureDefaultAccount(a.getTenantId(), LoanBook.INSURANCE_PAYABLE, ctx.userId());
            lines.add(book.credit(loan, LoanBook.INSURANCE_PAYABLE, premium));
        }
        if (deferred.signum() > 0) {
            lines.add(book.credit(loan, book.deferredFeeAccount(v), deferred));
            EirSchedule.Result eir = EirSchedule.compute(principal, deferred, rows.stream().map(LoanInstalment::getPrincipalDue).toList(),
                    rows.stream().map(LoanInstalment::getInterestDue).toList(), round(BigDecimal.ONE, a.getCurrency()).scale());
            loan.setEirRate(eir.periodicRate());
            loan.setDeferredFees(deferred);
            for (int k = 0; k < rows.size(); k++) rows.get(k).setFeeAmortisation(eir.release().get(k));
            instalmentRepository.saveAll(rows);
            loan = loanRepository.save(loan);
        }
        if (feeTax.signum() > 0) lines.add(book.credit(loan, book.gl(v, GlRole.TAX_PAYABLE), feeTax).withTaxBase(taxedBase));
        LoanTransaction t = book.newTransaction(loan, LoanTransactionType.DISBURSEMENT, principal, a.getDisbursementChannel(), today,
                a.getDisbursementRequestedBy());
        t.setPrincipalPart(principal);
        t.setFeePart(feeBase.add(feeTax));
        t.setExternalRef(a.getDisbursementReference());
        t.setIdempotencyKey("DISBURSE:" + a.getId()); // one application is paid out once
        t.setNarration("Disbursement of " + a.getApplicationNo() + "; net paid " + net.toPlainString());
        t = transactionRepository.save(t);
        t.setJournalEntryId(book.post(loan, "LOAN_DISBURSED:" + loan.getId(), "LOAN_DISBURSED", "Disbursement", today, lines, ctx.userId()));
        transactionRepository.save(t);
        book.recordCash(a.getTenantId(), leg, false, net, t, a.getDisbursementRequestedBy());
        if (a.getDisbursementChannel() == Channel.MOBILE_MONEY && mobilePayouts != null && mobilePayouts.enabled()) {
            // BP-22 steps 6-7: sent to the customer's own registered phone once this commits; booked to 2496 until paid
            glAccounts.ensureDefaultAccount(a.getTenantId(), LoanBook.MOBILE_PAYOUT_CLEARING, ctx.userId());
            var who = customerService.getForKyc(a.getTenantId(), a.getCustomerId());
            mobilePayouts.request(new tz.com.microfinace.payments.services.MobilePayouts.Request(a.getTenantId(),
                    tz.com.microfinace.payments.entities.MobilePayout.Kind.LOAN_DISBURSEMENT, loan.getId(), loan.getLoanNo(), net, a.getCurrency(),
                    who.phone(), who.displayName(), a.getBranchId(), ctx.userId()));
        }
        if (a.getDisbursementChannel() == Channel.RAIL) {
            payoutGate.requireReady(a.getTenantId(), a.getDisbursementReference(), a.getId());
            payoutGate.release(a.getTenantId(), a.getDisbursementReference(), loan.getId(), loan.getLoanNo(), net, a.getCurrency(), a.getBranchId(), ctx.userId());
        }
        if (a.getDisbursementChannel() == Channel.ISLAMIC_ASSET) {
            // the receivable becomes the sale price: the profit sold but not yet earned is deferred (BP-67 step 6)
            book.syncDeferredProfit(loan, v, rows, today, ctx.userId());
            loan = loanRepository.save(loan);
            islamicGate.sold(a.getTenantId(), a.getId(), loan.getId(), loan.getLoanNo(), today, ctx.userId());
        }
        if (payoff.signum() > 0) {
            loanService.settle(a.getRefinancesLoanId(), new RepaymentRequest(payoff, Channel.REFINANCE, a.getApplicationNo(), "Refinanced by " + loan.getLoanNo()),
                    "REFINANCE:" + a.getId(), ctx);
        }

        a.setStatus(ApplicationStatus.DISBURSED);
        a.setLoanId(loan.getId());
        applicationRepository.save(a);
        log.info("Loan {} of {} disbursed ({} net), authorised by {}", loan.getLoanNo(), principal, net, ctx.userId());
        eventPublisher.publishEvent(new LoanEvent(LoanEvent.Type.LOAN_DISBURSED, loan.getTenantId(), loan.getId(), loan.getLoanNo(), loan.getCustomerId(),
                loan.getPrincipal(), ctx.userId()));
        return queries.response(loan, true);
    }

    @Override
    @Transactional
    public void linkToGroup(UUID applicationId, UUID groupId, UUID groupApplicationId, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        requireStatus(a, ApplicationStatus.DRAFT);
        a.setGroupId(groupId);
        a.setGroupApplicationId(groupApplicationId);
        applicationRepository.save(a);
    }

    @Override
    @Transactional
    public void markChannel(UUID applicationId, String channel, AuthContext ctx) {
        LoanApplication a = find(applicationId, ctx);
        a.setChannel(channel);
        applicationRepository.save(a);
    }

    private static final Set<ApplicationStatus> GUARANTEE_OPEN = EnumSet.of(ApplicationStatus.DRAFT, ApplicationStatus.SUBMITTED, ApplicationStatus.RECOMMENDED);

    @Override
    @Transactional(readOnly = true)
    public List<GuaranteeRequest> guaranteeRequestsFor(UUID tenantId, UUID customerId) {
        List<GuaranteeRequest> out = new ArrayList<>();
        for (LoanApplication a : applicationRepository.findGuaranteedBy(tenantId, customerId, GUARANTEE_OPEN)) {
            for (Guarantor g : a.getGuarantors()) {
                if (customerId.equals(g.getCustomerId())) {
                    out.add(new GuaranteeRequest(a.getId(), a.getApplicationNo(), a.getCustomerId(), a.getAmount(), a.getCurrency(), g.getGuaranteedAmount(), g.getAccepted(),
                            a.getStatus().name()));
                }
            }
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal guaranteeExposure(UUID tenantId, UUID customerId) {
        BigDecimal total = BigDecimal.ZERO;
        Set<ApplicationStatus> live = EnumSet.of(ApplicationStatus.DRAFT, ApplicationStatus.SUBMITTED, ApplicationStatus.RECOMMENDED, ApplicationStatus.APPROVED,
                ApplicationStatus.ACCEPTED, ApplicationStatus.DISBURSEMENT_PENDING, ApplicationStatus.DISBURSED);
        for (LoanApplication a : applicationRepository.findGuaranteedBy(tenantId, customerId, live)) {
            if (a.getStatus() == ApplicationStatus.DISBURSED && (a.getLoanId() == null
                    || loanRepository.findById(a.getLoanId()).map(l -> l.getStatus() != LoanStatus.ACTIVE).orElse(true))) continue;
            for (Guarantor g : a.getGuarantors()) {
                if (customerId.equals(g.getCustomerId()) && Boolean.TRUE.equals(g.getAccepted()) && g.getGuaranteedAmount() != null) total = total.add(g.getGuaranteedAmount());
            }
        }
        return total;
    }

    @Override
    @Transactional
    public void guarantorDecision(UUID tenantId, UUID applicationId, UUID customerId, boolean accept) {
        LoanApplication a = applicationRepository.findByIdAndTenantId(applicationId, tenantId)
                .orElseThrow(() -> new AfriException("Application not found", ResponseEnum.NOT_FOUND));
        if (!GUARANTEE_OPEN.contains(a.getStatus())) throw new AfriException("The application is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        Guarantor g = a.getGuarantors().stream().filter(x -> customerId.equals(x.getCustomerId())).findFirst()
                .orElseThrow(() -> new AfriException("You are not a guarantor of this application", ResponseEnum.FORBIDDEN));
        if (accept && !Boolean.TRUE.equals(g.getAccepted())) {
            String problem = exposureProblem(tenantId, g, a.getCurrency());
            if (problem != null) throw new AfriException(problem, ResponseEnum.VALIDATION_ERROR);
        }
        g.setAccepted(accept);
        applicationRepository.save(a);
        log.info("Guarantor {} {} application {}", customerId, accept ? "accepted" : "declined", a.getApplicationNo());
    }

    /**
     * BP-19 step 6: what a guarantor who is a customer guarantees across all live loans, plus this guarantee, may not
     * exceed {@code loans.guarantor.exposure-multiple} times their savings. Checked when the guarantee is accepted on any
     * channel and again at each stage of the application, so the staff path is held to the same limit as self-service.
     */
    List<String> guarantorExposureProblems(LoanApplication a) {
        List<String> out = new ArrayList<>();
        for (Guarantor g : a.getGuarantors()) {
            if (!Boolean.TRUE.equals(g.getAccepted())) continue;
            String p = exposureProblem(a.getTenantId(), g, a.getCurrency());
            if (p != null) out.add(p);
        }
        return out;
    }

    private String exposureProblem(UUID tenantId, Guarantor g, String currency) {
        if (g.getCustomerId() == null || g.getGuaranteedAmount() == null || exposureMultiple <= 0) return null;
        BigDecimal elsewhere = guaranteeExposure(tenantId, g.getCustomerId());
        // an acceptance already counted in "elsewhere" for this application is not counted twice
        BigDecimal after = Boolean.TRUE.equals(g.getAccepted()) ? elsewhere : elsewhere.add(g.getGuaranteedAmount());
        BigDecimal saved = savingsDirectory.totalBalance(tenantId, g.getCustomerId(), currency);
        BigDecimal limit = (saved == null ? BigDecimal.ZERO : saved).multiply(BigDecimal.valueOf(exposureMultiple));
        if (after.compareTo(limit) <= 0) return null;
        return "a guarantor would guarantee " + after.toPlainString() + " in total, above their limit of " + limit.toPlainString()
                + " (" + exposureMultiple + " times their savings)";
    }

    /** What it takes today to settle the loan a top-up refinances; zero for an ordinary application. */
    private BigDecimal refinancePayoff(LoanApplication a, LocalDate today) {
        if (a.getRefinancesLoanId() == null) return BigDecimal.ZERO;
        Loan old = loanRepository.findByIdAndTenantId(a.getRefinancesLoanId(), a.getTenantId())
                .orElseThrow(() -> new AfriException("The loan this top-up refinances is not found", ResponseEnum.NOT_FOUND));
        if (old.getStatus() != LoanStatus.ACTIVE) {
            throw new AfriException("Loan " + old.getLoanNo() + ", which this top-up refinances, is " + old.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        return book.payoff(old, instalmentRepository.findByLoanIdOrderByNumber(old.getId()), productCatalog.getVersion(old.getTenantId(), old.getProductVersionId()),
                today).quote().getTotal();
    }

    // ---------------------------------------------------------------- checks

    /** Copies the request into the application and recalculates its schedule figures. */
    private VersionResponse apply(LoanApplication a, ApplicationRequest r, AuthContext ctx) {
        CustomerProductView customer = customerService.getForProducts(a.getTenantId(), r.getCustomerId());
        UUID branchId = r.getBranchId() != null ? r.getBranchId() : customer.branchId();
        if (branchId == null) {
            throw new AfriException("Choose the branch of the loan", ResponseEnum.VALIDATION_ERROR);
        }
        orgUnitDirectory.requireOperatingUnit(a.getTenantId(), branchId);
        VersionResponse v = productCatalog.requireSellable(a.getTenantId(), r.getProductId(), branchId, LocalDate.now());
        if (v.getFamily() != ProductFamily.LOAN) {
            throw new AfriException(v.getProductName() + " is not a loan product", ResponseEnum.VALIDATION_ERROR);
        }
        a.setCustomerId(customer.id());
        a.setProductId(v.getProductId());
        a.setProductVersionId(v.getId());
        a.setBranchId(branchId);
        a.setCurrency(v.getCurrency());
        a.setAmount(r.getAmount());
        a.setTenure(r.getTenure());
        a.setFrequency(r.getFrequency());
        a.setRate(r.getRate() != null ? r.getRate() : v.getLoanTerms().getDefaultRate());
        a.setPurpose(blankToNull(r.getPurpose()));
        a.setMonthlyIncome(r.getMonthlyIncome());
        a.setMonthlyExpenses(r.getMonthlyExpenses());
        a.setOtherDebtInstalments(r.getOtherDebtInstalments());
        a.getGuarantors().clear();
        Optional.ofNullable(r.getGuarantors()).ifPresent(list -> list.forEach(g -> {
            g.seal(a.getTenantId()); // phone and ID number encrypted with the institution's key (BP-52)
            a.getGuarantors().add(g);
        }));
        a.getCollateral().clear();
        Optional.ofNullable(r.getCollateral()).ifPresent(a.getCollateral()::addAll);
        a.getDocuments().clear();
        Optional.ofNullable(r.getDocuments()).ifPresent(a.getDocuments()::addAll);
        if (withinTerms(a, v).isEmpty()) {
            ScheduleCalculator.Schedule s = scheduleFor(a, v, LocalDate.now());
            a.setInstalmentAmount(s.lines().stream().map(ScheduleCalculator.Line::total).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO));
            a.setTotalPayable(s.totalPayable().add(s.upfrontFees()).add(s.deductedFees()));
            a.setApr(s.apr());
        } else {
            a.setInstalmentAmount(null);
            a.setTotalPayable(null);
            a.setApr(null);
        }
        return v;
    }

    List<String> checks(LoanApplication a, VersionResponse v, AuthContext ctx) {
        return checks(a, v, ctx, null);
    }

    /**
     * Everything that must hold before the application goes forward (BP-17 step 2, BP-18 step 3, BP-19, BP-64).
     * @param stage SUBMIT or APPROVE: the credit bureau may be asked and the debt-burden check is recorded; null = a preview
     */
    List<String> checks(LoanApplication a, VersionResponse v, AuthContext ctx, String stage) {
        List<String> open = new ArrayList<>();
        CustomerProductView customer = customerService.getForProducts(a.getTenantId(), a.getCustomerId());
        if (!customer.isActive()) open.add("the customer is " + customer.status());
        List<String> unmet = ProductEligibility.unmet(customer, v, kycService.approvedTier(a.getTenantId(), a.getCustomerId()), LocalDate.now());
        if (!unmet.isEmpty()) open.add(v.getProductName() + " is only " + String.join(", ", unmet));
        open.addAll(withinTerms(a, v));
        int cycle = (int) loanRepository.countByTenantIdAndCustomerId(a.getTenantId(), a.getCustomerId()) + 1;
        if ((v.getMinLoanCycle() != null && cycle < v.getMinLoanCycle()) || (v.getMaxLoanCycle() != null && cycle > v.getMaxLoanCycle())) {
            open.add("this would be loan " + cycle + "; the product is for loan cycles " + Optional.ofNullable(v.getMinLoanCycle()).orElse(1)
                    + " to " + Optional.ofNullable(v.getMaxLoanCycle()).map(String::valueOf).orElse("any"));
        }
        boolean duplicate = applicationRepository.findByTenantIdAndCustomerIdAndProductIdAndStatusIn(a.getTenantId(), a.getCustomerId(), a.getProductId(), OPEN)
                .stream().anyMatch(other -> !other.getId().equals(a.getId()));
        if (duplicate) open.add("the customer already has an open application for this product");
        loanRepository.findByTenantIdAndCustomerIdAndStatus(a.getTenantId(), a.getCustomerId(), LoanStatus.ACTIVE).stream()
                .filter(l -> l.getDpd() > 0 && !l.getId().equals(a.getRefinancesLoanId())).findFirst()
                .ifPresent(l -> open.add("loan " + l.getLoanNo() + " is " + l.getDpd() + " days in arrears"));
        if (v.getMinSavingsRatioPercent() != null && v.getMinSavingsRatioPercent().signum() > 0) {
            BigDecimal needed = round(a.getAmount().multiply(v.getMinSavingsRatioPercent()).divide(HUNDRED, MathContext.DECIMAL64), a.getCurrency());
            BigDecimal saved = savingsDirectory.totalBalance(a.getTenantId(), a.getCustomerId(), a.getCurrency());
            if (saved.compareTo(needed) < 0) {
                open.add("savings of " + saved.toPlainString() + " are below the required " + v.getMinSavingsRatioPercent().stripTrailingZeros().toPlainString()
                        + "% (" + needed.toPlainString() + ")");
            }
        }
        if (a.getMonthlyIncome() == null) {
            open.add("record the customer's monthly income and expenses");
        } else if (a.getInstalmentAmount() != null) {
            BigDecimal net = a.getMonthlyIncome().subtract(Optional.ofNullable(a.getMonthlyExpenses()).orElse(BigDecimal.ZERO))
                    .subtract(Optional.ofNullable(a.getOtherDebtInstalments()).orElse(BigDecimal.ZERO));
            BigDecimal monthly = a.getInstalmentAmount().multiply(BigDecimal.valueOf(a.getFrequency().periodsPerYear()))
                    .divide(BigDecimal.valueOf(12), MathContext.DECIMAL64);
            BigDecimal cap = net.max(BigDecimal.ZERO).multiply(book.settings(a.getTenantId()).getMaxInstalmentToIncomePercent()).divide(HUNDRED, MathContext.DECIMAL64);
            if (monthly.compareTo(cap) > 0) {
                open.add("the instalment (about " + round(monthly, a.getCurrency()).toPlainString() + " a month) is above "
                        + book.settings(a.getTenantId()).getMaxInstalmentToIncomePercent().stripTrailingZeros().toPlainString()
                        + "% of net income (" + round(cap, a.getCurrency()).toPlainString() + ")");
            }
        }
        if (v.getCategory() == ProductCategory.SALARY && a.getInstalmentAmount() != null) { // payroll lending (BP-45): within the employer's deduction cap
            if (payrollGate == null) open.add("payroll lending is not set up");
            else open.addAll(payrollGate.problems(a.getTenantId(), a.getCustomerId(), a.getId(), a.getInstalmentAmount()
                    .multiply(BigDecimal.valueOf(a.getFrequency().periodsPerYear())).divide(BigDecimal.valueOf(12), 2, java.math.RoundingMode.HALF_UP)));
        }
        if (a.getMonthlyIncome() != null) { // over-indebtedness across lenders (BP-64): a hard stop, no override
            DebtBurden.Result burden = debtBurden.assess(a, stage != null, ctx.userId());
            open.addAll(burden.reasons());
            if (stage != null) debtBurden.record(a, burden, stage, ctx.userId());
        }
        LoanTerms t = v.getLoanTerms();
        long accepted = a.getGuarantors().stream().filter(g -> Boolean.TRUE.equals(g.getAccepted())).count();
        if (t.getGuarantorsRequired() != null && accepted < t.getGuarantorsRequired()) {
            open.add(accepted + " of " + t.getGuarantorsRequired() + " required guarantor(s) have accepted");
        }
        open.addAll(guarantorExposureProblems(a));
        if ("APPROVE".equals(stage) && FieldVerificationService.PENDING.equals(a.getFieldVerification())) open.add("the field verification visit is not reported yet");
        CollateralGate.Cover cover = collateralGate == null ? null : collateralGate.cover(a.getTenantId(), a.getId(), a.getAmount());
        if (cover != null) open.addAll(cover.problems());
        if (Boolean.TRUE.equals(t.getCollateralRequired()) && a.getCollateral().isEmpty() && (cover == null || cover.pledges() == 0)) open.add("collateral is required");
        Set<DocumentType> have = new HashSet<>();
        for (ApplicationDocument d : a.getDocuments()) {
            if (fileService.getFileById(d.getUploadId().toString(), ctx) != null) have.add(d.getType());
        }
        if (v.getRequiredDocuments() != null) {
            List<String> missing = v.getRequiredDocuments().stream().filter(d -> !have.contains(d)).map(Enum::name).sorted().toList();
            if (!missing.isEmpty()) open.add("documents missing: " + String.join(", ", missing));
        }
        return open;
    }

    private static List<String> withinTerms(LoanApplication a, VersionResponse v) {
        LoanTerms t = v.getLoanTerms();
        List<String> out = new ArrayList<>();
        if (a.getAmount().compareTo(t.getMinAmount()) < 0 || a.getAmount().compareTo(t.getMaxAmount()) > 0) {
            out.add("the amount must be " + t.getMinAmount().toPlainString() + " to " + t.getMaxAmount().toPlainString());
        }
        if (a.getTenure() < t.getMinTenure() || a.getTenure() > t.getMaxTenure()) {
            out.add("the tenure must be " + t.getMinTenure() + " to " + t.getMaxTenure() + " instalments");
        }
        if (!v.getRepaymentFrequencies().contains(a.getFrequency())) out.add("repayments are " + v.getRepaymentFrequencies());
        if (a.getRate().compareTo(t.getMinRate()) < 0 || a.getRate().compareTo(t.getMaxRate()) > 0) {
            out.add("the rate must be " + t.getMinRate().stripTrailingZeros().toPlainString() + "% to " + t.getMaxRate().stripTrailingZeros().toPlainString() + "%");
        }
        return out;
    }

    static ScheduleCalculator.Schedule schedule(LoanApplication a, VersionResponse v, LocalDate disbursedOn) {
        return schedule(a, v, disbursedOn, null);
    }

    /** The schedule of the first payout: the whole amount, or the first tranche; due dates moved by {@code businessDays} when the product asks for it. */
    static ScheduleCalculator.Schedule schedule(LoanApplication a, VersionResponse v, LocalDate disbursedOn, java.util.function.UnaryOperator<LocalDate> businessDays) {
        LoanTerms t = v.getLoanTerms();
        return ScheduleCalculator.calculate(new ScheduleCalculator.Input(payoutPrincipal(a), a.getTenure(), a.getFrequency(), t.getInterestMethod(), a.getRate(),
                t.getDaysInYear() == null ? 365 : t.getDaysInYear(), Optional.ofNullable(t.getGracePeriods()).orElse(0),
                Optional.ofNullable(t.getMoratoriumDays()).orElse(0), disbursedOn, v.getFees(), round(BigDecimal.ONE, a.getCurrency()).scale()),
                tz.com.microfinace.product.services.ProductServiceImpl.options(t, businessDays));
    }

    /** What the first payout lends: the first tranche when the approved amount is paid out in tranches (BP-22). */
    static BigDecimal payoutPrincipal(LoanApplication a) {
        return a.getFirstTrancheAmount() != null ? a.getFirstTrancheAmount() : a.getAmount();
    }

    ScheduleCalculator.Schedule scheduleFor(LoanApplication a, VersionResponse v, LocalDate disbursedOn) {
        return schedule(a, v, disbursedOn, dueDates == null ? null : dueDates.of(a.getTenantId()));
    }

    /** Above the single-approver limit, the committee of the branch (or the nearest one above it) decides. */
    private Optional<CommitteeDirectory.CommitteeView> committeeDecides(LoanApplication a) {
        if (approvalMatrix != null) { // the approval matrix: amount bands, insiders to the board (BP-20)
            ApprovalMatrix.Route r = approvalMatrix.route(a);
            a.setApprovalLevel(r.level());
            r.committee().ifPresent(c -> a.setCommitteeId(c.id()));
            return r.committee();
        }
        BigDecimal limit = book.settings(a.getTenantId()).getSingleApproverLimit();
        if (limit == null || a.getAmount().compareTo(limit) <= 0) return Optional.empty();
        CommitteeDirectory.CommitteeView c = committeeDirectory.committeeFor(a.getTenantId(), a.getBranchId())
                .orElseThrow(() -> new AfriException("Loans above " + limit.toPlainString() + " need a credit committee, and none covers this branch",
                        ResponseEnum.VALIDATION_ERROR));
        a.setCommitteeId(c.id());
        return Optional.of(c);
    }

    private static void vote(LoanApplication a, CommitteeDirectory.CommitteeView c, boolean approve, String comment, AuthContext ctx) {
        if (!c.memberUserIds().contains(ctx.userId())) {
            throw new AfriException("Only members of " + c.name() + " decide on this loan", ResponseEnum.FORBIDDEN);
        }
        if (a.getVotes().stream().anyMatch(v -> v.getUserId().equals(ctx.userId()))) {
            throw new AfriException("You have already voted on this application", ResponseEnum.VALIDATION_ERROR);
        }
        a.getVotes().add(new ApprovalVote(ctx.userId(), approve, blankToNull(comment), LocalDateTime.now()));
    }

    /** Approvers are never the loan officer who prepared the application or the analyst who recommended it (BP-20 step 2). */
    private static void requireIndependent(LoanApplication a, AuthContext ctx) {
        AccessChangeRequest.requireDifferent(a.getCreatedBy(), ctx.userId());
        if (Objects.equals(a.getRecommendedBy(), ctx.userId())) {
            throw new AfriException("The analyst who recommended the loan cannot decide on it", ResponseEnum.FORBIDDEN);
        }
    }

    private VersionResponse sellable(LoanApplication a) {
        return productCatalog.requireSellable(a.getTenantId(), a.getProductId(), a.getBranchId(), LocalDate.now());
    }

    private ApplicationResponse response(LoanApplication a, VersionResponse v, List<String> openChecks) {
        String productName = v != null ? v.getProductName() : null;
        return new ApplicationResponse(a.getId(), a.getApplicationNo(), a.getCustomerId(), a.getProductId(), a.getProductVersionId(), productName,
                a.getBranchId(), a.getOfficerId(), a.getCurrency(), a.getAmount(), a.getTenure(), a.getFrequency(), a.getRate(), a.getPurpose(),
                a.getStatus(), a.getMonthlyIncome(), a.getMonthlyExpenses(), a.getOtherDebtInstalments(), a.getInstalmentAmount(), a.getTotalPayable(),
                a.getApr(), List.copyOf(a.getGuarantors()), List.copyOf(a.getCollateral()), List.copyOf(a.getDocuments()), openChecks,
                a.getRecommendedBy(), a.getRecommended(), a.getCreditMemo(), a.getCommitteeId(), List.copyOf(a.getVotes()), a.getDecidedBy(),
                a.getDecidedAt(), a.getDecisionComment(), a.getOfferExpiresOn(), a.getAcceptedAt(), a.getDisbursementChannel(),
                a.getDisbursementRequestedBy(), a.getLoanId(), a.getCreatedBy(), a.getCreatedAt(), a.getRefinancesLoanId(), a.getPartnerClientId(),
                a.getPartnerReference(), a.getApprovalLevel(), a.getDecisionDueAt(), a.getFirstTrancheAmount(), a.getFieldVerification());
    }

    private static void requireStatus(LoanApplication a, ApplicationStatus required) {
        if (a.getStatus() != required) {
            throw new AfriException("The application is " + a.getStatus() + ", not " + required, ResponseEnum.VALIDATION_ERROR);
        }
    }

    private LoanApplication find(UUID id, AuthContext ctx) {
        return applicationRepository.findByIdAndTenantId(id, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Loan application not found", ResponseEnum.NOT_FOUND));
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("Loans belong to an institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
