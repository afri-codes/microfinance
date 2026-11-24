package tz.com.microfinace.bnpl.services;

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
import tz.com.microfinace.bnpl.entities.*;
import tz.com.microfinace.bnpl.repositories.*;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.loans.dto.LoanResponse;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.openBanking.entities.ApiClient;
import tz.com.microfinace.openBanking.repositories.ApiClientRepository;
import tz.com.microfinace.openBanking.services.Webhooks;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.ProductCategory;
import tz.com.microfinace.product.entities.RepaymentFrequency;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.product.services.ScheduleCalculator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Buy now, pay later (BP-69). A merchant is onboarded with KYB, its settlement account and discount rate. Its checkout
 * system creates a checkout (API, or the QR in store carries the code); the customer opens it in the app, sees their
 * limit and the key facts of each plan, and accepts with their PIN: the plan is granted on the lending engine at once and
 * the price becomes owed to the merchant (merchant payable 2498). Returns reduce the plan; merchants are settled net of
 * refunds and their discount, by two people. Merchants hear of each step by signed webhook.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Bnpl implements SubledgerSource {
    static final String DISCOUNT_INCOME = "4250";
    static final String CUSTOMER_REFUNDS = "2410";
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final BnplMerchantRepository merchantRepository;
    private final BnplSettingsRepository settingsRepository;
    private final BnplCheckoutRepository checkoutRepository;
    private final BnplRefundRepository refundRepository;
    private final BnplSettlementRepository settlementRepository;
    private final LoanApplicationService applications;
    private final LoanService loans;
    private final LoanBook loanBook;
    private final ProductCatalog productCatalog;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final ApiClientRepository clientRepository;
    private final Webhooks webhooks;
    private final tz.com.microfinace.fieldOps.services.OrgUnitDirectory orgUnitDirectory;
    @PersistenceContext
    private EntityManager entityManager;

    public record MerchantRequest(String name, String registrationNo, String tin, String ownerName, String phone, String address, UUID kybFileId, String clientId,
                                  UUID productId, BigDecimal discountRate, BigDecimal maxBasket, Channel settlementChannel, String settlementAccount,
                                  String settlementAccountName, UUID branchId) {
    }

    public record CheckoutRequest(String orderRef, BigDecimal amount, String currency, String description) {
    }

    public record RefundRequest(BigDecimal amount, String reason, String refundRef) {
    }

    /** What the customer may spend now: the limit (grows with each plan repaid), what open plans use, and why not, if not. */
    public record Limit(BigDecimal limit, BigDecimal used, BigDecimal available, int openPlans, int repaidPlans, List<String> reasons) {
    }

    /** One way to pay: the key facts the customer accepts (BP-64). */
    public record Plan(int instalments, RepaymentFrequency frequency, BigDecimal instalment, BigDecimal totalPayable, BigDecimal cost, BigDecimal apr,
                       List<ScheduleCalculator.Line> schedule) {
    }

    public record CustomerCheckout(UUID checkoutId, String code, String merchant, String orderRef, String description, BigDecimal amount, String currency,
                                   BnplCheckout.Status status, LocalDateTime expiresAt, Limit limit, boolean eligible, List<Plan> plans) {
    }

    // ---------------------------------------------------------------- merchants and settings (staff)

    @Transactional
    public BnplMerchant propose(MerchantRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || blank(r.name()) || blank(r.registrationNo()) || blank(r.ownerName()) || r.kybFileId() == null || blank(r.clientId()) || r.productId() == null
                || r.discountRate() == null || r.maxBasket() == null || r.settlementChannel() == null || blank(r.settlementAccount()) || blank(r.settlementAccountName())
                || r.branchId() == null) {
            throw new AfriException("Give the business name, registration number, owner, the KYB documents, the merchant's partner client, the BNPL product, "
                    + "the discount rate, the largest basket, the settlement account and the branch that looks after the merchant", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.discountRate().signum() < 0 || r.discountRate().compareTo(BigDecimal.TEN) > 0) throw new AfriException("The discount rate is 0 to 10%", ResponseEnum.VALIDATION_ERROR);
        if (r.settlementChannel() != Channel.BANK && r.settlementChannel() != Channel.MOBILE_MONEY) {
            throw new AfriException("Merchants are settled by bank or mobile money", ResponseEnum.VALIDATION_ERROR);
        }
        requireFile(tenantId, r.kybFileId());
        clientRepository.findByClientId(r.clientId().trim()).orElseThrow(() -> new AfriException("Partner client " + r.clientId() + " is not registered", ResponseEnum.NOT_FOUND));
        VersionResponse v = productCatalog.requireSellable(tenantId, r.productId(), null, LocalDate.now());
        if (v.getCategory() != ProductCategory.BNPL) throw new AfriException(v.getProductName() + " is not a BNPL product", ResponseEnum.VALIDATION_ERROR);
        orgUnitDirectory.requireOperatingUnit(tenantId, r.branchId());
        BnplMerchant m = new BnplMerchant();
        m.setTenantId(tenantId);
        m.setMerchantNo(DocumentNumbers.next("MER", no -> merchantRepository.existsByTenantIdAndMerchantNo(tenantId, no)));
        m.setName(r.name().trim());
        m.setRegistrationNo(r.registrationNo().trim());
        m.setTin(blank(r.tin()) ? null : r.tin().trim());
        m.setOwnerName(r.ownerName().trim());
        m.setPhone(blank(r.phone()) ? null : r.phone().trim());
        m.setAddress(blank(r.address()) ? null : r.address().trim());
        m.setKybFileId(r.kybFileId());
        m.setClientId(r.clientId().trim());
        m.setProductId(r.productId());
        m.setDiscountRate(r.discountRate());
        m.setMaxBasket(r.maxBasket());
        m.setSettlementChannel(r.settlementChannel());
        m.setSettlementAccount(r.settlementAccount().trim());
        m.setSettlementAccountName(r.settlementAccountName().trim());
        m.setBranchId(r.branchId());
        m.setProposedBy(ctx.userId());
        m.setCreatedBy(ctx.userId());
        return merchantRepository.save(m);
    }

    /** Approve (the KYB is checked) or reject, by someone other than the proposer; suspend or reinstate an active merchant. */
    @Transactional
    public BnplMerchant decide(UUID id, BnplMerchant.Status to, String reason, AuthContext ctx) {
        BnplMerchant m = merchant(id, ctx);
        boolean ok = switch (to) {
            case ACTIVE -> m.getStatus() == BnplMerchant.Status.PROPOSED || m.getStatus() == BnplMerchant.Status.SUSPENDED;
            case REJECTED -> m.getStatus() == BnplMerchant.Status.PROPOSED;
            case SUSPENDED -> m.getStatus() == BnplMerchant.Status.ACTIVE;
            default -> false;
        };
        if (!ok) throw new AfriException("Merchant " + m.getMerchantNo() + " is " + m.getStatus() + " and cannot become " + to, ResponseEnum.VALIDATION_ERROR);
        if (to != BnplMerchant.Status.ACTIVE && blank(reason)) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        if (m.getStatus() == BnplMerchant.Status.PROPOSED) {
            AccessChangeRequest.requireDifferent(m.getProposedBy(), ctx.userId());
            m.setApprovedBy(ctx.userId());
            m.setApprovedAt(LocalDateTime.now());
        }
        if (to == BnplMerchant.Status.ACTIVE) {
            glAccounts.ensureDefaultAccount(m.getTenantId(), LoanBook.MERCHANT_PAYABLE, ctx.userId());
            glAccounts.ensureDefaultAccount(m.getTenantId(), DISCOUNT_INCOME, ctx.userId());
        }
        m.setStatus(to);
        m.setStatusReason(blank(reason) ? null : reason.trim());
        m.setUpdatedBy(ctx.userId());
        return merchantRepository.save(m);
    }

    @Transactional(readOnly = true)
    public List<BnplMerchant> merchants(AuthContext ctx) {
        return merchantRepository.findByTenantIdOrderByName(requireTenant(ctx));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> merchantView(UUID id, AuthContext ctx) {
        BnplMerchant m = merchant(id, ctx);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("merchant", m);
        List<BnplCheckout> unsettled = checkoutRepository.findByMerchantIdAndStatusAndSettlementIdIsNull(m.getId(), BnplCheckout.Status.APPROVED);
        List<BnplRefund> refunds = refundRepository.findByMerchantIdAndSettlementIdIsNull(m.getId());
        out.put("unsettledSales", unsettled.size());
        out.put("unsettledGross", sum(unsettled.stream().map(BnplCheckout::getAmount)));
        out.put("unsettledRefunds", sum(refunds.stream().map(BnplRefund::getAmount)));
        out.put("unsettledDiscount", sum(unsettled.stream().map(BnplCheckout::getDiscountAmount)));
        out.put("settlements", settlementRepository.findByMerchantIdOrderByCreatedAtDesc(m.getId()));
        return out;
    }

    @Transactional
    public BnplSettings settings(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return settingsRepository.findByTenantId(tenantId).orElseGet(() -> defaults(tenantId));
    }

    @Transactional
    public BnplSettings updateSettings(BnplSettings r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.getEntryLimit() == null || r.getLimitStep() == null || r.getMaxLimit() == null || r.getEntryLimit().signum() <= 0
                || r.getMaxLimit().compareTo(r.getEntryLimit()) < 0 || r.getLimitStep().signum() < 0 || r.getMaxOpenPlans() < 1 || r.getCheckoutMinutes() < 5
                || r.getCheckoutMinutes() > 1440) {
            throw new AfriException("Give a positive first limit, a step, a cap at least the first limit, at least one open plan, and 5 to 1440 minutes for a checkout",
                    ResponseEnum.VALIDATION_ERROR);
        }
        BnplSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> defaults(tenantId));
        s.setEntryLimit(r.getEntryLimit());
        s.setLimitStep(r.getLimitStep());
        s.setMaxLimit(r.getMaxLimit());
        s.setMaxOpenPlans(r.getMaxOpenPlans());
        s.setCheckoutMinutes(r.getCheckoutMinutes());
        s.setUpdatedBy(ctx.userId());
        return settingsRepository.save(s);
    }

    @Transactional(readOnly = true)
    public List<BnplCheckout> checkouts(AuthContext ctx) {
        return checkoutRepository.findTop200ByTenantIdAndStatusInOrderByCreatedAtDesc(requireTenant(ctx), EnumSet.allOf(BnplCheckout.Status.class));
    }

    // ---------------------------------------------------------------- the merchant's checkout system (partner API)

    /** The active merchant this partner client is at the institution. */
    @Transactional(readOnly = true)
    public BnplMerchant merchantOf(UUID tenantId, ApiClient client) {
        return merchantRepository.findFirstByTenantIdAndClientIdAndStatus(tenantId, client.getClientId(), BnplMerchant.Status.ACTIVE)
                .orElseThrow(() -> new AfriException("You are not an active BNPL merchant of this institution", ResponseEnum.FORBIDDEN));
    }

    @Transactional
    public BnplCheckout createCheckout(BnplMerchant m, CheckoutRequest r) {
        if (r == null || blank(r.orderRef()) || r.amount() == null || r.amount().signum() <= 0) {
            throw new AfriException("Give your order reference and a positive amount", ResponseEnum.VALIDATION_ERROR);
        }
        Optional<BnplCheckout> again = checkoutRepository.findByMerchantIdAndOrderRef(m.getId(), r.orderRef().trim());
        if (again.isPresent()) return expire(again.get()); // the same order again: the same checkout
        if (r.amount().compareTo(m.getMaxBasket()) > 0) {
            throw new AfriException("Above this merchant's largest BNPL basket of " + m.getMaxBasket().toPlainString(), ResponseEnum.VALIDATION_ERROR);
        }
        VersionResponse v = productCatalog.requireSellable(m.getTenantId(), m.getProductId(), null, LocalDate.now());
        if (r.currency() != null && !r.currency().equalsIgnoreCase(v.getCurrency())) {
            throw new AfriException("Checkouts are in " + v.getCurrency(), ResponseEnum.VALIDATION_ERROR);
        }
        BnplCheckout c = new BnplCheckout();
        c.setTenantId(m.getTenantId());
        c.setMerchantId(m.getId());
        c.setCode(code(m.getTenantId()));
        c.setOrderRef(r.orderRef().trim());
        c.setAmount(r.amount().setScale(2, RoundingMode.HALF_UP));
        c.setCurrency(v.getCurrency());
        c.setDescription(blank(r.description()) ? null : truncate(r.description().trim(), 500));
        c.setExpiresAt(LocalDateTime.now().plusMinutes(settingsOf(m.getTenantId()).getCheckoutMinutes()));
        return checkoutRepository.save(c);
    }

    @Transactional
    public BnplCheckout merchantCheckout(BnplMerchant m, UUID id) {
        return expire(checkoutRepository.findByIdAndMerchantId(id, m.getId()).orElseThrow(() -> new AfriException("Checkout not found", ResponseEnum.NOT_FOUND)));
    }

    @Transactional
    public BnplCheckout cancel(BnplMerchant m, UUID id) {
        BnplCheckout c = merchantCheckout(m, id);
        if (c.getStatus() != BnplCheckout.Status.CREATED) throw new AfriException("The checkout is " + c.getStatus() + "; refund an approved one instead", ResponseEnum.VALIDATION_ERROR);
        c.setStatus(BnplCheckout.Status.CANCELLED);
        c.setDecidedAt(LocalDateTime.now());
        return checkoutRepository.save(c);
    }

    /**
     * A return (BP-69 step 5): Dr merchant payable; Cr the plan (applied as a payment through the MERCHANT channel), and
     * Cr customer refunds held for what the customer already paid beyond the reduced price.
     */
    @Transactional
    public BnplRefund refund(BnplMerchant m, UUID id, RefundRequest r) {
        BnplCheckout c = merchantCheckout(m, id);
        if (r == null || r.amount() == null || r.amount().signum() <= 0 || blank(r.refundRef())) {
            throw new AfriException("Give a positive amount and your refund reference", ResponseEnum.VALIDATION_ERROR);
        }
        Optional<BnplRefund> again = refundRepository.findByCheckoutIdAndMerchantRef(c.getId(), r.refundRef().trim());
        if (again.isPresent()) return again.get();
        if (c.getStatus() != BnplCheckout.Status.APPROVED) throw new AfriException("Only an approved purchase can be refunded", ResponseEnum.VALIDATION_ERROR);
        BigDecimal left = c.getAmount().subtract(c.getRefunded());
        if (r.amount().compareTo(left) > 0) throw new AfriException("At most " + left.toPlainString() + " of this purchase is left to refund", ResponseEnum.VALIDATION_ERROR);
        AuthContext system = new AuthContext(null, c.getTenantId(), null, "MERCHANT");
        BigDecimal owed = owedOnLoan(c.getLoanId());
        BigDecimal applied = r.amount().min(owed), excess = r.amount().subtract(applied);
        BnplRefund f = new BnplRefund();
        f.setTenantId(c.getTenantId());
        f.setMerchantId(m.getId());
        f.setCheckoutId(c.getId());
        f.setMerchantRef(r.refundRef().trim());
        f.setAmount(r.amount());
        f.setReason(blank(r.reason()) ? null : truncate(r.reason().trim(), 500));
        f.setAppliedToPlan(applied);
        f.setDueToCustomer(excess);
        f = refundRepository.save(f);
        if (applied.signum() > 0) {
            loans.repay(c.getLoanId(), new RepaymentRequest(applied, Channel.MERCHANT, "REFUND-" + f.getId(), "Merchant refund " + f.getMerchantRef() + " for " + c.getOrderRef()),
                    "BNPL_REFUND:" + f.getId(), system);
        }
        if (excess.signum() > 0) { // already paid by the customer: held for them until paid back
            postingService.post(new PostingService.Posting(c.getTenantId(), "BNPL_REFUND_DUE:" + f.getId(), "BNPL_REFUND_DUE", LocalDate.now(),
                    "Refund due to the customer for " + c.getOrderRef() + " (" + c.getLoanNo() + ")", c.getCurrency(),
                    List.of(PostingService.Line.debit(LoanBook.MERCHANT_PAYABLE, m.getBranchId(), excess), PostingService.Line.credit(CUSTOMER_REFUNDS, m.getBranchId(), excess)), null));
        }
        c.setRefunded(c.getRefunded().add(r.amount()));
        checkoutRepository.save(c);
        notify(m, "bnpl.refund.processed", Map.of("checkoutId", c.getId().toString(), "orderRef", c.getOrderRef(), "refundRef", f.getMerchantRef(),
                "amount", r.amount(), "appliedToPlan", applied, "dueToCustomer", excess));
        return f;
    }

    // ---------------------------------------------------------------- the customer (app)

    @Transactional(readOnly = true)
    public Limit limit(UUID tenantId, UUID customerId) {
        BnplSettings s = settingsOf(tenantId);
        List<BnplCheckout> plans = checkoutRepository.findByTenantIdAndCustomerIdAndStatus(tenantId, customerId, BnplCheckout.Status.APPROVED);
        BigDecimal used = BigDecimal.ZERO;
        int open = 0, repaid = 0;
        for (BnplCheckout p : plans) {
            String status = loanStatus(p.getLoanId());
            if ("ACTIVE".equals(status)) {
                open++;
                used = used.add(owedOnLoan(p.getLoanId()));
            } else if ("CLOSED".equals(status) && p.getRefunded().compareTo(p.getAmount()) < 0) {
                repaid++;
            }
        }
        BigDecimal limit = s.getEntryLimit().add(s.getLimitStep().multiply(BigDecimal.valueOf(repaid))).min(s.getMaxLimit());
        List<String> reasons = new ArrayList<>();
        if (open >= s.getMaxOpenPlans()) reasons.add("you already have " + open + " open BNPL plan(s)");
        Long late = entityManager.createQuery("select count(l) from Loan l where l.tenantId = :t and l.customerId = :c and l.dpd > 0"
                + " and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE", Long.class).setParameter("t", tenantId).setParameter("c", customerId).getSingleResult();
        if (late > 0) reasons.add("a loan of yours is in arrears");
        return new Limit(limit, used, limit.subtract(used).max(BigDecimal.ZERO), open, repaid, reasons);
    }

    @Transactional
    public CustomerCheckout open(UUID tenantId, UUID customerId, String code) {
        BnplCheckout c = byCode(tenantId, code);
        BnplMerchant m = merchantRepository.findById(c.getMerchantId()).orElseThrow();
        Limit l = limit(tenantId, customerId);
        List<String> reasons = new ArrayList<>(l.reasons());
        if (c.getAmount().compareTo(l.available()) > 0) reasons.add("the price is above what you can spend now (" + l.available().toPlainString() + ")");
        boolean eligible = c.getStatus() == BnplCheckout.Status.CREATED && reasons.isEmpty() && m.getStatus() == BnplMerchant.Status.ACTIVE;
        Limit shown = new Limit(l.limit(), l.used(), l.available(), l.openPlans(), l.repaidPlans(), reasons);
        return new CustomerCheckout(c.getId(), c.getCode(), m.getName(), c.getOrderRef(), c.getDescription(), c.getAmount(), c.getCurrency(), c.getStatus(),
                c.getExpiresAt(), shown, eligible, eligible ? plans(m, c.getAmount()) : List.of());
    }

    /** The customer accepted the key facts of a plan (with the PIN, checked by the caller): the plan is granted and the merchant paid. */
    @Transactional
    public CustomerCheckout accept(UUID tenantId, UUID customerId, UUID actorId, String code, int instalments) {
        BnplCheckout c = byCode(tenantId, code);
        if (c.getStatus() != BnplCheckout.Status.CREATED) throw new AfriException("This checkout is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        BnplMerchant m = merchantRepository.findById(c.getMerchantId()).orElseThrow();
        if (m.getStatus() != BnplMerchant.Status.ACTIVE) throw new AfriException("The merchant is not taking BNPL now", ResponseEnum.VALIDATION_ERROR);
        CustomerCheckout view = open(tenantId, customerId, code);
        if (!view.eligible()) { // answered, not thrown: the decline is kept and the merchant told
            decline(c, m, customerId, "Not eligible: " + String.join("; ", view.limit().reasons()));
            return new CustomerCheckout(c.getId(), c.getCode(), m.getName(), c.getOrderRef(), c.getDescription(), c.getAmount(), c.getCurrency(), c.getStatus(),
                    c.getExpiresAt(), view.limit(), false, List.of());
        }
        Plan plan = view.plans().stream().filter(p -> p.instalments() == instalments).findFirst()
                .orElseThrow(() -> new AfriException("Choose one of the plans offered", ResponseEnum.VALIDATION_ERROR));
        // the lending engine's own checks (customer, eligibility, arrears, AML, fraud): a refusal leaves the checkout open
        LoanResponse loan = applications.instantLoan(new LoanApplicationService.InstantLoanRequest(customerId, m.getProductId(), c.getAmount(), plan.instalments(),
                plan.frequency(), "BNPL at " + m.getName() + ": " + (c.getDescription() == null ? c.getOrderRef() : c.getDescription()), Channel.MERCHANT,
                "BNPL-" + c.getCode(), m.getProposedBy()), new AuthContext(actorId, tenantId, null, "CUSTOMER"));
        c.setStatus(BnplCheckout.Status.APPROVED);
        c.setCustomerId(customerId);
        c.setTenure(plan.instalments());
        c.setFrequency(plan.frequency());
        c.setLoanId(loan.getId());
        c.setLoanNo(loan.getLoanNo());
        c.setDecidedAt(LocalDateTime.now());
        c.setDiscountAmount(c.getAmount().multiply(m.getDiscountRate()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
        checkoutRepository.save(c);
        log.info("BNPL checkout {} at {} approved: plan {} ({} x {})", c.getCode(), m.getName(), loan.getLoanNo(), plan.instalments(), plan.frequency());
        notify(m, "bnpl.checkout.approved", Map.of("checkoutId", c.getId().toString(), "orderRef", c.getOrderRef(), "amount", c.getAmount(), "planNo", loan.getLoanNo()));
        return new CustomerCheckout(c.getId(), c.getCode(), m.getName(), c.getOrderRef(), c.getDescription(), c.getAmount(), c.getCurrency(), c.getStatus(),
                c.getExpiresAt(), view.limit(), false, List.of(plan));
    }

    @Transactional
    public BnplCheckout declineByCustomer(UUID tenantId, UUID customerId, String code) {
        BnplCheckout c = byCode(tenantId, code);
        if (c.getStatus() != BnplCheckout.Status.CREATED) throw new AfriException("This checkout is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        return decline(c, merchantRepository.findById(c.getMerchantId()).orElseThrow(), customerId, "Declined by the customer");
    }

    // ---------------------------------------------------------------- settlement (staff)

    /** The merchant's sales since the last settlement, less refunds and the merchant discount. */
    @Transactional
    public BnplSettlement prepareSettlement(UUID merchantId, AuthContext ctx) {
        BnplMerchant m = merchant(merchantId, ctx);
        if (settlementRepository.existsByMerchantIdAndStatus(m.getId(), BnplSettlement.Status.PREPARED)) {
            throw new AfriException("A settlement of " + m.getName() + " is waiting to be paid", ResponseEnum.VALIDATION_ERROR);
        }
        List<BnplCheckout> sales = checkoutRepository.findByMerchantIdAndStatusAndSettlementIdIsNull(m.getId(), BnplCheckout.Status.APPROVED);
        List<BnplRefund> refunds = refundRepository.findByMerchantIdAndSettlementIdIsNull(m.getId());
        BigDecimal gross = sum(sales.stream().map(BnplCheckout::getAmount)), back = sum(refunds.stream().map(BnplRefund::getAmount)),
                discount = sum(sales.stream().map(BnplCheckout::getDiscountAmount));
        BigDecimal net = gross.subtract(back).subtract(discount);
        if (net.signum() <= 0) {
            throw new AfriException("Nothing to pay " + m.getName() + ": sales " + gross.toPlainString() + ", refunds " + back.toPlainString() + ", discount "
                    + discount.toPlainString(), ResponseEnum.VALIDATION_ERROR);
        }
        BnplSettlement x = new BnplSettlement();
        x.setTenantId(m.getTenantId());
        x.setMerchantId(m.getId());
        x.setSettlementNo(DocumentNumbers.next("BST", no -> settlementRepository.existsByTenantIdAndSettlementNo(m.getTenantId(), no)));
        x.setSales(sales.size());
        x.setGross(gross);
        x.setRefunds(back);
        x.setDiscount(discount);
        x.setNet(net);
        x.setPreparedBy(ctx.userId());
        x.setCreatedBy(ctx.userId());
        x = settlementRepository.save(x);
        for (BnplCheckout c : sales) c.setSettlementId(x.getId());
        for (BnplRefund f : refunds) f.setSettlementId(x.getId());
        checkoutRepository.saveAll(sales);
        refundRepository.saveAll(refunds);
        return x;
    }

    /** Paid by someone other than the preparer: Dr merchant payable; Cr settlement channel (net) and merchant discount income. */
    @Transactional
    public BnplSettlement paySettlement(UUID id, String bankReference, AuthContext ctx) {
        BnplSettlement x = settlementRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Settlement not found", ResponseEnum.NOT_FOUND));
        if (x.getStatus() != BnplSettlement.Status.PREPARED) throw new AfriException("The settlement is " + x.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(x.getPreparedBy(), ctx.userId());
        if (blank(bankReference)) throw new AfriException("Give the transfer reference of the payment to the merchant", ResponseEnum.VALIDATION_ERROR);
        BnplMerchant m = merchantRepository.findById(x.getMerchantId()).orElseThrow();
        String currency = checkoutRepository.findBySettlementId(x.getId()).stream().map(BnplCheckout::getCurrency).findFirst().orElse(null);
        String paidFrom = loanBook.channel(x.getTenantId(), m.getBranchId(), m.getSettlementChannel(), ctx.userId(), false, x.getNet(), currency).accountCode();
        BigDecimal owed = x.getGross().subtract(x.getRefunds());
        x.setJournalEntryId(postingService.post(new PostingService.Posting(x.getTenantId(), "BNPL_SETTLED:" + x.getId(), "BNPL_MERCHANT_SETTLED", LocalDate.now(),
                "BNPL settlement " + x.getSettlementNo() + " to " + m.getName() + " (" + bankReference.trim() + ")", currency,
                List.of(PostingService.Line.debit(LoanBook.MERCHANT_PAYABLE, m.getBranchId(), owed), PostingService.Line.credit(paidFrom, m.getBranchId(), x.getNet()),
                        PostingService.Line.credit(DISCOUNT_INCOME, m.getBranchId(), x.getDiscount())), ctx.userId())).getId());
        x.setStatus(BnplSettlement.Status.PAID);
        x.setPaidBy(ctx.userId());
        x.setPaidAt(LocalDateTime.now());
        x.setBankReference(bankReference.trim());
        x = settlementRepository.save(x);
        notify(m, "bnpl.settlement.paid", Map.of("settlementNo", x.getSettlementNo(), "sales", x.getSales(), "gross", x.getGross(), "refunds", x.getRefunds(),
                "discount", x.getDiscount(), "net", x.getNet(), "reference", x.getBankReference()));
        return x;
    }

    // ---------------------------------------------------------------- reconciliation: what is owed to merchants

    @Override
    public String name() {
        return "BNPL merchant payable";
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (BnplMerchant m : merchantRepository.findByTenantIdOrderByName(tenantId)) {
            for (BnplCheckout c : checkoutRepository.findByMerchantIdAndStatusAndSettlementIdIsNull(m.getId(), BnplCheckout.Status.APPROVED)) {
                out.merge(LoanBook.MERCHANT_PAYABLE + "|" + c.getCurrency(), c.getAmount(), BigDecimal::add);
            }
            for (BnplRefund f : refundRepository.findByMerchantIdAndSettlementIdIsNull(m.getId())) {
                String currency = checkoutRepository.findById(f.getCheckoutId()).map(BnplCheckout::getCurrency).orElse("");
                out.merge(LoanBook.MERCHANT_PAYABLE + "|" + currency, f.getAmount().negate(), BigDecimal::add);
            }
            // prepared, not yet paid: still owed
            for (BnplSettlement x : settlementRepository.findByMerchantIdOrderByCreatedAtDesc(m.getId())) {
                if (x.getStatus() != BnplSettlement.Status.PREPARED) continue;
                String currency = checkoutRepository.findBySettlementId(x.getId()).stream().map(BnplCheckout::getCurrency).findFirst().orElse("");
                out.merge(LoanBook.MERCHANT_PAYABLE + "|" + currency, x.getGross().subtract(x.getRefunds()), BigDecimal::add);
            }
        }
        out.values().removeIf(v -> v.signum() == 0);
        return out;
    }

    @Override
    public boolean debitNormal() {
        return false;
    }

    // ---------------------------------------------------------------- helpers

    /** The plans a customer may choose: the product's tenures (at most four), at its first repayment frequency. */
    List<Plan> plans(BnplMerchant m, BigDecimal amount) {
        VersionResponse v = productCatalog.requireSellable(m.getTenantId(), m.getProductId(), null, LocalDate.now());
        RepaymentFrequency f = new TreeSet<>(v.getRepaymentFrequencies()).first();
        int min = v.getLoanTerms().getMinTenure(), max = v.getLoanTerms().getMaxTenure();
        SortedSet<Integer> tenures = new TreeSet<>();
        for (int k = 0; k < 4; k++) tenures.add(min + (int) Math.round((max - min) * k / 3.0));
        List<Plan> out = new ArrayList<>();
        if (amount.compareTo(v.getLoanTerms().getMinAmount()) < 0 || amount.compareTo(v.getLoanTerms().getMaxAmount()) > 0) return out;
        for (int n : tenures) {
            ScheduleCalculator.Schedule s = ScheduleCalculator.calculate(new ScheduleCalculator.Input(amount, n, f, v.getLoanTerms().getInterestMethod(),
                    v.getLoanTerms().getDefaultRate(), Optional.ofNullable(v.getLoanTerms().getDaysInYear()).orElse(365),
                    Optional.ofNullable(v.getLoanTerms().getGracePeriods()).orElse(0), 0, LocalDate.now(), v.getFees(), 2));
            BigDecimal instalment = s.lines().stream().map(ScheduleCalculator.Line::total).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
            out.add(new Plan(n, f, instalment, s.totalPayable().add(s.upfrontFees()), s.totalInterest().add(s.totalFees()), s.apr(), s.lines()));
        }
        return out;
    }

    private BnplCheckout decline(BnplCheckout c, BnplMerchant m, UUID customerId, String reason) {
        c.setStatus(BnplCheckout.Status.DECLINED);
        c.setCustomerId(customerId);
        c.setDecidedAt(LocalDateTime.now());
        c.setDeclineReason(truncate(reason, 500));
        c = checkoutRepository.save(c);
        notify(m, "bnpl.checkout.declined", Map.of("checkoutId", c.getId().toString(), "orderRef", c.getOrderRef()));
        return c;
    }

    private BnplCheckout byCode(UUID tenantId, String code) {
        String normalised = code == null ? "" : code.trim().toUpperCase(Locale.ROOT).replaceFirst("^MFBNPL:[^:]*:", "");
        return expire(checkoutRepository.findByTenantIdAndCode(tenantId, normalised).orElseThrow(() -> new AfriException("Checkout not found", ResponseEnum.NOT_FOUND)));
    }

    private BnplCheckout expire(BnplCheckout c) {
        if (c.getStatus() == BnplCheckout.Status.CREATED && c.getExpiresAt().isBefore(LocalDateTime.now())) {
            c.setStatus(BnplCheckout.Status.EXPIRED);
            c = checkoutRepository.save(c);
        }
        return c;
    }

    private void notify(BnplMerchant m, String type, Map<String, Object> data) {
        clientRepository.findByClientId(m.getClientId()).ifPresent(client -> webhooks.send(client, type, data));
    }

    private BigDecimal owedOnLoan(UUID loanId) {
        if (loanId == null) return BigDecimal.ZERO;
        BigDecimal v = entityManager.createQuery("select coalesce(sum(i.principalDue - i.principalPaid + i.interestDue - i.interestPaid + i.feeDue - i.feePaid"
                + " + i.penaltyDue - i.penaltyPaid), 0) from LoanInstalment i, Loan l where i.loanId = l.id and l.id = :id"
                + " and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE", BigDecimal.class).setParameter("id", loanId).getSingleResult();
        return v == null ? BigDecimal.ZERO : v;
    }

    private String loanStatus(UUID loanId) {
        if (loanId == null) return null;
        return entityManager.createQuery("select l.status from Loan l where l.id = :id", Object.class).setParameter("id", loanId).getResultStream()
                .findFirst().map(String::valueOf).orElse(null);
    }

    private String code(UUID tenantId) {
        String c;
        do {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 8; i++) b.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
            c = b.toString();
        } while (checkoutRepository.existsByTenantIdAndCode(tenantId, c));
        return c;
    }

    private BnplSettings settingsOf(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            BnplSettings s = new BnplSettings();
            s.setTenantId(tenantId);
            return s;
        });
    }

    private BnplSettings defaults(UUID tenantId) {
        BnplSettings s = new BnplSettings();
        s.setTenantId(tenantId);
        return settingsRepository.save(s);
    }

    private BnplMerchant merchant(UUID id, AuthContext ctx) {
        return merchantRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Merchant not found", ResponseEnum.NOT_FOUND));
    }

    private void requireFile(UUID tenantId, UUID fileId) {
        Long n = entityManager.createQuery("select count(u) from Upload u where u.id = :id and u.tenantId = :t", Long.class)
                .setParameter("id", fileId).setParameter("t", tenantId).getSingleResult();
        if (n == 0) throw new AfriException("File " + fileId + " not found", ResponseEnum.NOT_FOUND);
    }

    private static BigDecimal sum(java.util.stream.Stream<BigDecimal> values) {
        return values.filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String truncate(String s, int n) {
        return s == null || s.length() <= n ? s : s.substring(0, n);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
