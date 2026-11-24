package tz.com.microfinace.valueChain.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.loans.services.ValueChainGate;
import tz.com.microfinace.valueChain.entities.*;
import tz.com.microfinace.valueChain.repositories.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Agricultural value-chain finance (BP-70): tripartite agreements; inputs delivered to each farmer against a delivery
 * note, confirmed by a second person, financed by a loan paid to the supplier payable (2497), not to the farmer; the
 * supplier paid in batches; the offtaker's deductions from sale proceeds (or a weather-index insurance payout) applied
 * to each farmer's loan from a file reconciled per farmer, with excess held for refund and shortfalls listed for the
 * group guarantee and collections.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ValueChain implements ValueChainGate, SubledgerSource {
    private static final String SUSPENSE = "2410";
    private static final BigDecimal TOLERANCE = BigDecimal.ONE;

    private final VcAgreementRepository agreementRepository;
    private final VcDeliveryRepository deliveryRepository;
    private final VcSupplierPaymentRepository paymentRepository;
    private final VcRemittanceRepository remittanceRepository;
    private final VcRemittanceLineRepository lineRepository;
    private final LoanService loanService;
    private final LoanBook loanBook;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final ReportService reportService;
    private final PlatformTransactionManager transactionManager;
    @PersistenceContext
    private EntityManager entityManager;

    public record AgreementRequest(UUID groupId, UUID productId, String crop, String season, LocalDate plantingOn, LocalDate harvestOn, String supplierName,
                                   String supplierAccount, String offtakerName, String offtakerAccount, String inputPackage, BigDecimal maxPerFarmer,
                                   String insurancePolicy, List<UUID> documentIds) {
    }

    public record DeliveryRequest(UUID customerId, UUID applicationId, String deliveryNoteNo, String items, BigDecimal value, LocalDate deliveredOn, UUID fileId) {
    }

    public record RemittanceRow(String customerNo, BigDecimal grossSale, BigDecimal deduction) {
    }

    public record RemittanceRequest(VcRemittance.Source source, String reference, BigDecimal remittedTotal, List<RemittanceRow> rows) {
    }

    public record RemittanceView(VcRemittance remittance, List<VcRemittanceLine> lines) {
    }

    public record AgreementView(VcAgreement agreement, List<VcDelivery> deliveries, List<VcSupplierPayment> supplierPayments, List<VcRemittance> remittances,
                                Map<String, Object> position) {
    }

    // ---------------------------------------------------------------- agreements

    @Transactional
    public VcAgreement create(AgreementRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.groupId() == null || r.productId() == null || blank(r.crop()) || blank(r.season()) || r.plantingOn() == null || r.harvestOn() == null
                || blank(r.supplierName()) || blank(r.supplierAccount()) || blank(r.offtakerName()) || blank(r.inputPackage()) || r.maxPerFarmer() == null) {
            throw new AfriException("Give the group, product, crop, season, planting and harvest dates, supplier and its account, offtaker, input package and the maximum per farmer",
                    ResponseEnum.VALIDATION_ERROR);
        }
        if (!r.harvestOn().isAfter(r.plantingOn())) throw new AfriException("Harvest comes after planting", ResponseEnum.VALIDATION_ERROR);
        if (count("select count(g) from CustomerGroup g where g.id = :id and g.tenantId = :t", r.groupId(), tenantId) == 0) {
            throw new AfriException("Group not found", ResponseEnum.NOT_FOUND);
        }
        if (count("select count(p) from Product p where p.id = :id and p.tenantId = :t", r.productId(), tenantId) == 0) throw new AfriException("Product not found", ResponseEnum.NOT_FOUND);
        VcAgreement a = new VcAgreement();
        a.setTenantId(tenantId);
        a.setAgreementNo(DocumentNumbers.next("VC", no -> agreementRepository.existsByTenantIdAndAgreementNo(tenantId, no)));
        a.setGroupId(r.groupId());
        a.setProductId(r.productId());
        a.setCrop(r.crop().trim());
        a.setSeason(r.season().trim());
        a.setPlantingOn(r.plantingOn());
        a.setHarvestOn(r.harvestOn());
        a.setSupplierName(r.supplierName().trim());
        a.setSupplierAccount(r.supplierAccount().trim());
        a.setOfftakerName(r.offtakerName().trim());
        a.setOfftakerAccount(blank(r.offtakerAccount()) ? null : r.offtakerAccount().trim());
        a.setInputPackage(r.inputPackage().trim());
        a.setMaxPerFarmer(r.maxPerFarmer());
        a.setInsurancePolicy(blank(r.insurancePolicy()) ? null : r.insurancePolicy().trim());
        a.setDocumentIds(r.documentIds() == null || r.documentIds().isEmpty() ? null : String.join(",", r.documentIds().stream().map(UUID::toString).toList()));
        a.setCreatedBy(ctx.userId());
        return agreementRepository.save(a);
    }

    @Transactional
    public VcAgreement decide(UUID id, boolean approve, AuthContext ctx) {
        VcAgreement a = agreement(id, ctx);
        if (a.getStatus() != VcAgreement.Status.DRAFT) throw new AfriException("The agreement is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(a.getCreatedBy(), ctx.userId());
        if (approve && a.getDocumentIds() == null) throw new AfriException("Attach the signed tripartite agreement first", ResponseEnum.VALIDATION_ERROR);
        a.setStatus(approve ? VcAgreement.Status.ACTIVE : VcAgreement.Status.REJECTED);
        a.setApprovedBy(ctx.userId());
        a.setApprovedAt(LocalDateTime.now());
        if (approve) glAccounts.ensureDefaultAccount(a.getTenantId(), LoanBook.SUPPLIER_PAYABLE, ctx.userId());
        return agreementRepository.save(a);
    }

    @Transactional(readOnly = true)
    public List<VcAgreement> agreements(AuthContext ctx) {
        return agreementRepository.findByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    @Transactional(readOnly = true)
    public AgreementView get(UUID id, AuthContext ctx) {
        VcAgreement a = agreement(id, ctx);
        List<VcDelivery> deliveries = deliveryRepository.findByAgreementIdOrderByDeliveredOn(a.getId());
        Map<String, Object> position = new LinkedHashMap<>();
        BigDecimal outstanding = BigDecimal.ZERO;
        int loans = 0;
        for (VcDelivery d : deliveries) {
            UUID loanId = loanOf(a.getTenantId(), d.getApplicationId());
            if (loanId == null) continue;
            loans++;
            outstanding = outstanding.add(outstanding(loanId));
        }
        position.put("farmersWithInputs", deliveries.stream().map(VcDelivery::getCustomerId).distinct().count());
        position.put("inputsDelivered", deliveries.stream().map(VcDelivery::getValue).reduce(BigDecimal.ZERO, BigDecimal::add));
        position.put("loans", loans);
        position.put("outstanding", outstanding);
        position.put("owedToSupplier", owedToSupplier(a));
        position.put("afterHarvest", LocalDate.now().isAfter(a.getHarvestOn()));
        return new AgreementView(a, deliveries, paymentRepository.findByAgreementIdOrderByCreatedAt(a.getId()), remittanceRepository.findByAgreementIdOrderByCreatedAt(a.getId()), position);
    }

    // ---------------------------------------------------------------- deliveries

    @Transactional
    public VcDelivery recordDelivery(UUID agreementId, DeliveryRequest r, AuthContext ctx) {
        VcAgreement a = active(agreement(agreementId, ctx));
        if (r == null || r.customerId() == null || r.applicationId() == null || blank(r.deliveryNoteNo()) || blank(r.items()) || r.value() == null || r.value().signum() <= 0) {
            throw new AfriException("Give the farmer, the loan application, the delivery note number, the items and their value", ResponseEnum.VALIDATION_ERROR);
        }
        if (entityManager.createQuery("select count(m) from GroupMember m where m.groupId = :g and m.tenantId = :t and m.leftOn is null and m.customerId = :c", Long.class)
                .setParameter("g", a.getGroupId()).setParameter("t", a.getTenantId()).setParameter("c", r.customerId()).getSingleResult() == 0) {
            throw new AfriException("The farmer is not a member of the agreement's group", ResponseEnum.VALIDATION_ERROR);
        }
        Object[] app = entityManager.createQuery("select x.customerId, x.productId, x.amount from LoanApplication x where x.id = :id and x.tenantId = :t", Object[].class)
                .setParameter("id", r.applicationId()).setParameter("t", a.getTenantId()).getResultStream().findFirst()
                .orElseThrow(() -> new AfriException("Loan application not found", ResponseEnum.NOT_FOUND));
        if (!r.customerId().equals(app[0]) || !a.getProductId().equals(app[1])) {
            throw new AfriException("The application must be the farmer's, for the agreement's product", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.value().compareTo(a.getMaxPerFarmer()) > 0) throw new AfriException("Above the agreement's " + a.getMaxPerFarmer() + " per farmer", ResponseEnum.VALIDATION_ERROR);
        if (deliveryRepository.findByTenantIdAndDeliveryNoteNo(a.getTenantId(), r.deliveryNoteNo().trim()).isPresent()) {
            throw new AfriException("Delivery note " + r.deliveryNoteNo() + " is already recorded", ResponseEnum.VALIDATION_ERROR);
        }
        VcDelivery d = new VcDelivery();
        d.setTenantId(a.getTenantId());
        d.setAgreementId(a.getId());
        d.setCustomerId(r.customerId());
        d.setApplicationId(r.applicationId());
        d.setDeliveryNoteNo(r.deliveryNoteNo().trim());
        d.setItems(r.items().trim());
        d.setValue(r.value().setScale(2, RoundingMode.HALF_UP));
        d.setDeliveredOn(r.deliveredOn() == null ? LocalDate.now() : r.deliveredOn());
        d.setFileId(r.fileId());
        d.setCreatedBy(ctx.userId());
        return deliveryRepository.save(d);
    }

    /** By someone other than who recorded it: the farmer received the inputs on the note. */
    @Transactional
    public VcDelivery confirmDelivery(UUID id, AuthContext ctx) {
        VcDelivery d = deliveryRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Delivery not found", ResponseEnum.NOT_FOUND));
        if (d.getStatus() != VcDelivery.Status.RECORDED) throw new AfriException("The delivery is " + d.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(d.getCreatedBy(), ctx.userId());
        if (d.getFileId() == null) throw new AfriException("Attach the signed delivery note first", ResponseEnum.VALIDATION_ERROR);
        d.setStatus(VcDelivery.Status.CONFIRMED);
        d.setConfirmedBy(ctx.userId());
        d.setConfirmedAt(LocalDateTime.now());
        return deliveryRepository.save(d);
    }

    /** The loan pays for exactly the inputs on a confirmed delivery note of the farmer's application. */
    @Override
    @Transactional(readOnly = true)
    public void requireDelivery(UUID tenantId, UUID applicationId, String deliveryNoteNo, BigDecimal amount) {
        VcDelivery d = deliveryRepository.findByTenantIdAndDeliveryNoteNo(tenantId, deliveryNoteNo)
                .orElseThrow(() -> new AfriException("No delivery note " + deliveryNoteNo, ResponseEnum.VALIDATION_ERROR));
        if (!d.getApplicationId().equals(applicationId)) throw new AfriException("Delivery note " + deliveryNoteNo + " is for another application", ResponseEnum.VALIDATION_ERROR);
        if (d.getStatus() == VcDelivery.Status.RECORDED) throw new AfriException("Delivery note " + deliveryNoteNo + " is not confirmed yet", ResponseEnum.VALIDATION_ERROR);
        if (d.getValue().compareTo(amount) != 0) {
            throw new AfriException("The loan (" + amount + ") must equal the inputs delivered (" + d.getValue() + ")", ResponseEnum.VALIDATION_ERROR);
        }
        VcAgreement a = agreementRepository.findById(d.getAgreementId()).orElseThrow();
        if (a.getStatus() != VcAgreement.Status.ACTIVE) throw new AfriException("Agreement " + a.getAgreementNo() + " is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
    }

    // ---------------------------------------------------------------- the supplier

    /** The financed, confirmed deliveries not yet paid, at what the loans put into the supplier payable. */
    @Transactional
    public VcSupplierPayment prepareSupplierPayment(UUID agreementId, AuthContext ctx) {
        VcAgreement a = active(agreement(agreementId, ctx));
        if (paymentRepository.findByAgreementIdOrderByCreatedAt(a.getId()).stream().anyMatch(p -> p.getStatus() == VcSupplierPayment.Status.PREPARED)) {
            throw new AfriException("A payment is already waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        List<VcDelivery> due = new ArrayList<>();
        BigDecimal amount = BigDecimal.ZERO, value = BigDecimal.ZERO;
        for (VcDelivery d : deliveryRepository.findByAgreementIdOrderByDeliveredOn(a.getId())) {
            if (d.getStatus() != VcDelivery.Status.CONFIRMED) continue;
            BigDecimal net = netDisbursed(a.getTenantId(), d.getApplicationId());
            if (net == null) continue; // not paid out yet
            due.add(d);
            amount = amount.add(net);
            value = value.add(d.getValue());
        }
        if (due.isEmpty()) throw new AfriException("No financed deliveries are waiting for payment", ResponseEnum.VALIDATION_ERROR);
        VcSupplierPayment p = new VcSupplierPayment();
        p.setTenantId(a.getTenantId());
        p.setAgreementId(a.getId());
        p.setAmount(amount);
        p.setDeliveryValue(value);
        p.setDeliveries(due.size());
        p.setDeliveryIds(String.join(",", due.stream().map(d -> d.getId().toString()).toList()));
        p.setPreparedBy(ctx.userId());
        p.setCreatedBy(ctx.userId());
        return paymentRepository.save(p);
    }

    /** Dr supplier payable, Cr bank; by someone other than the preparer. */
    @Transactional
    public VcSupplierPayment paySupplier(UUID paymentId, String bankReference, AuthContext ctx) {
        VcSupplierPayment p = paymentRepository.findByIdAndTenantId(paymentId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Payment not found", ResponseEnum.NOT_FOUND));
        if (p.getStatus() != VcSupplierPayment.Status.PREPARED) throw new AfriException("The payment is " + p.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(p.getPreparedBy(), ctx.userId());
        if (blank(bankReference)) throw new AfriException("Give the bank transfer reference", ResponseEnum.VALIDATION_ERROR);
        VcAgreement a = agreementRepository.findById(p.getAgreementId()).orElseThrow();
        UUID branch = entityManager.createQuery("select g.branchId from CustomerGroup g where g.id = :id", UUID.class).setParameter("id", a.getGroupId()).getSingleResult();
        String bank = loanBook.channel(a.getTenantId(), branch, Channel.BANK, ctx.userId(), false, p.getAmount(), reportService.baseCurrency(a.getTenantId())).accountCode();
        UUID entry = postingService.post(new PostingService.Posting(a.getTenantId(), "VC_SUPPLIER_PAID:" + p.getId(), "VC_SUPPLIER_PAID", LocalDate.now(),
                "Inputs paid to " + a.getSupplierName() + " (" + a.getAgreementNo() + ", " + bankReference.trim() + ")", null,
                List.of(PostingService.Line.debit(LoanBook.SUPPLIER_PAYABLE, branch, p.getAmount()), PostingService.Line.credit(bank, branch, p.getAmount())), ctx.userId())).getId();
        for (String id : p.getDeliveryIds().split(",")) {
            VcDelivery d = deliveryRepository.findById(UUID.fromString(id)).orElseThrow();
            d.setStatus(VcDelivery.Status.PAID);
            d.setSupplierPaymentId(p.getId());
            deliveryRepository.save(d);
        }
        p.setStatus(VcSupplierPayment.Status.PAID);
        p.setApprovedBy(ctx.userId());
        p.setPaidAt(LocalDateTime.now());
        p.setBankReference(bankReference.trim());
        p.setJournalEntryId(entry);
        return paymentRepository.save(p);
    }

    // ---------------------------------------------------------------- the offtaker's deductions (and insurance payouts)

    @Transactional
    public RemittanceView importRemittance(UUID agreementId, RemittanceRequest r, AuthContext ctx) {
        VcAgreement a = active(agreement(agreementId, ctx));
        if (r == null || r.source() == null || blank(r.reference()) || r.remittedTotal() == null || r.rows() == null || r.rows().isEmpty()) {
            throw new AfriException("Give the source, the reference, the amount received and the rows", ResponseEnum.VALIDATION_ERROR);
        }
        if (remittanceRepository.existsByTenantIdAndReference(a.getTenantId(), r.reference().trim())) throw new AfriException("Remittance " + r.reference() + " is already imported", ResponseEnum.VALIDATION_ERROR);
        Map<String, UUID> members = new HashMap<>();
        entityManager.createQuery("select m.customerNo, m.customerId from GroupMember m where m.groupId = :g and m.tenantId = :t and m.leftOn is null", Object[].class)
                .setParameter("g", a.getGroupId()).setParameter("t", a.getTenantId()).getResultList().forEach(x -> members.put(String.valueOf(x[0]), (UUID) x[1]));
        Map<UUID, UUID> loans = new HashMap<>(); // farmer -> the agreement's active loan
        for (VcDelivery d : deliveryRepository.findByAgreementIdOrderByDeliveredOn(a.getId())) {
            UUID loanId = loanOf(a.getTenantId(), d.getApplicationId());
            if (loanId != null && outstanding(loanId).signum() > 0) loans.put(d.getCustomerId(), loanId);
        }
        VcRemittance x = new VcRemittance();
        x.setTenantId(a.getTenantId());
        x.setAgreementId(a.getId());
        x.setSource(r.source());
        x.setReference(r.reference().trim());
        x.setRemittedTotal(r.remittedTotal().setScale(2, RoundingMode.HALF_UP));
        x.setCreatedBy(ctx.userId());
        BigDecimal total = BigDecimal.ZERO;
        List<VcRemittanceLine> lines = new ArrayList<>();
        int n = 0;
        for (RemittanceRow row : r.rows()) {
            if (row == null || blank(row.customerNo()) || row.deduction() == null || row.deduction().signum() < 0) throw new AfriException("Row " + (n + 1) + ": customer number and deduction", ResponseEnum.VALIDATION_ERROR);
            VcRemittanceLine l = new VcRemittanceLine();
            l.setLineNo(++n);
            l.setCustomerNo(row.customerNo().trim());
            l.setGrossSale(row.grossSale());
            l.setDeduction(row.deduction().setScale(2, RoundingMode.HALF_UP));
            UUID customer = members.get(l.getCustomerNo());
            l.setCustomerId(customer);
            l.setLoanId(customer == null ? null : loans.get(customer));
            l.setOutstandingBefore(l.getLoanId() == null ? null : outstanding(l.getLoanId()));
            l.setStatus(l.getLoanId() == null ? VcRemittanceLine.Status.UNMATCHED : VcRemittanceLine.Status.MATCHED);
            l.setNote(customer == null ? "not a member of the group" : l.getLoanId() == null ? "no open loan under this agreement" : null);
            total = total.add(l.getDeduction());
            lines.add(l);
        }
        x.setLinesTotal(total);
        x.setStatus(total.subtract(x.getRemittedTotal()).abs().compareTo(TOLERANCE) <= 0 ? VcRemittance.Status.RECONCILED : VcRemittance.Status.MISMATCH);
        remittanceRepository.save(x);
        lines.forEach(l -> l.setRemittanceId(x.getId()));
        lineRepository.saveAll(lines);
        return new RemittanceView(x, lines);
    }

    /**
     * Applied by someone other than who imported it: each matched farmer's loan repaid up to what they owe (BANK, the
     * remittance reference), what is beyond it and the unmatched rows held in suspense for refund or tracing; after
     * harvest, what is still owed is the farmer's shortfall.
     */
    @Transactional
    public RemittanceView applyRemittance(UUID id, AuthContext ctx) {
        VcRemittance x = remittanceRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Remittance not found", ResponseEnum.NOT_FOUND));
        if (x.getStatus() == VcRemittance.Status.MISMATCH) {
            throw new AfriException("The file (" + x.getLinesTotal() + ") does not add up to the money received (" + x.getRemittedTotal() + "): ask for a corrected file", ResponseEnum.VALIDATION_ERROR);
        }
        if (x.getStatus() != VcRemittance.Status.RECONCILED) throw new AfriException("The remittance is " + x.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(x.getCreatedBy(), ctx.userId());
        VcAgreement a = agreementRepository.findById(x.getAgreementId()).orElseThrow();
        boolean afterHarvest = LocalDate.now().isAfter(a.getHarvestOn());
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        BigDecimal toSuspense = BigDecimal.ZERO;
        List<VcRemittanceLine> lines = lineRepository.findByRemittanceIdOrderByLineNo(x.getId());
        for (VcRemittanceLine l : lines) {
            if (l.getStatus() == VcRemittanceLine.Status.UNMATCHED) {
                toSuspense = toSuspense.add(l.getDeduction());
                continue;
            }
            BigDecimal owed = outstanding(l.getLoanId()), pay = l.getDeduction().min(owed);
            try {
                if (pay.signum() > 0) {
                    tx.executeWithoutResult(s -> loanService.repay(l.getLoanId(), new RepaymentRequest(pay, Channel.BANK, x.getReference() + "/" + l.getLineNo(),
                            (x.getSource() == VcRemittance.Source.INSURANCE ? "Weather-index insurance payout " : "Offtaker deduction ") + x.getReference()),
                            "VC:" + x.getId() + ":" + l.getLineNo(), ctx));
                }
                l.setApplied(pay);
                l.setExcess(l.getDeduction().subtract(pay));
                l.setShortfall(afterHarvest ? owed.subtract(pay).max(BigDecimal.ZERO) : BigDecimal.ZERO);
                l.setStatus(l.getExcess().signum() > 0 ? VcRemittanceLine.Status.OVERPAID : l.getShortfall().signum() > 0 ? VcRemittanceLine.Status.SHORTFALL
                        : VcRemittanceLine.Status.APPLIED);
                toSuspense = toSuspense.add(l.getExcess());
            } catch (RuntimeException e) {
                l.setStatus(VcRemittanceLine.Status.FAILED);
                l.setNote(trim(e.getMessage()));
                toSuspense = toSuspense.add(l.getDeduction());
            }
        }
        lineRepository.saveAll(lines);
        if (toSuspense.signum() > 0) {
            UUID branch = entityManager.createQuery("select g.branchId from CustomerGroup g where g.id = :id", UUID.class).setParameter("id", a.getGroupId()).getSingleResult();
            String bank = loanBook.channel(a.getTenantId(), branch, Channel.BANK, ctx.userId(), true, toSuspense, reportService.baseCurrency(a.getTenantId())).accountCode();
            postingService.post(new PostingService.Posting(a.getTenantId(), "VC_REMITTANCE_SUSPENSE:" + x.getId(), "VC_REMITTANCE_SUSPENSE", LocalDate.now(),
                    "Remittance " + x.getReference() + ": unmatched rows and amounts beyond what farmers owed", null,
                    List.of(PostingService.Line.debit(bank, branch, toSuspense), PostingService.Line.credit(SUSPENSE, branch, toSuspense)), ctx.userId()));
        }
        x.setStatus(VcRemittance.Status.APPLIED);
        x.setAppliedBy(ctx.userId());
        x.setAppliedAt(LocalDateTime.now());
        remittanceRepository.save(x);
        return new RemittanceView(x, lines);
    }

    /** After harvest: every farmer of the agreement still owing, for the group guarantee (BP-32) and collections (BP-28). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> shortfalls(UUID agreementId, AuthContext ctx) {
        VcAgreement a = agreement(agreementId, ctx);
        List<Map<String, Object>> out = new ArrayList<>();
        for (VcDelivery d : deliveryRepository.findByAgreementIdOrderByDeliveredOn(a.getId())) {
            UUID loanId = loanOf(a.getTenantId(), d.getApplicationId());
            if (loanId == null) continue;
            BigDecimal owed = outstanding(loanId);
            if (owed.signum() <= 0) continue;
            Object[] l = entityManager.createQuery("select l.loanNo, l.dpd from Loan l where l.id = :id", Object[].class).setParameter("id", loanId).getSingleResult();
            out.add(Map.of("customerId", d.getCustomerId(), "loanNo", l[0], "outstanding", owed, "daysPastDue", l[1], "afterHarvest", LocalDate.now().isAfter(a.getHarvestOn())));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public RemittanceView remittance(UUID id, AuthContext ctx) {
        VcRemittance x = remittanceRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Remittance not found", ResponseEnum.NOT_FOUND));
        return new RemittanceView(x, lineRepository.findByRemittanceIdOrderByLineNo(x.getId()));
    }

    // ---------------------------------------------------------------- reconciliation: the supplier payable

    @Override
    public String name() {
        return "Input supplier payable";
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        BigDecimal owed = BigDecimal.ZERO;
        for (VcDelivery d : deliveryRepository.findByTenantIdAndStatus(tenantId, VcDelivery.Status.CONFIRMED)) {
            BigDecimal net = netDisbursed(tenantId, d.getApplicationId());
            if (net != null) owed = owed.add(net);
        }
        return owed.signum() == 0 ? Map.of() : Map.of(LoanBook.SUPPLIER_PAYABLE + "|" + reportService.baseCurrency(tenantId), owed);
    }

    @Override
    public boolean debitNormal() {
        return false;
    }

    // ---------------------------------------------------------------- helpers

    private BigDecimal owedToSupplier(VcAgreement a) {
        BigDecimal owed = BigDecimal.ZERO;
        for (VcDelivery d : deliveryRepository.findByAgreementIdOrderByDeliveredOn(a.getId())) {
            if (d.getStatus() != VcDelivery.Status.CONFIRMED) continue;
            BigDecimal net = netDisbursed(a.getTenantId(), d.getApplicationId());
            if (net != null) owed = owed.add(net);
        }
        return owed;
    }

    /** What the loan's disbursement put into the supplier payable (amount less fees deducted), null if not paid out. */
    private BigDecimal netDisbursed(UUID tenantId, UUID applicationId) {
        return entityManager.createQuery("select t.amount - coalesce(t.feePart, 0) from LoanTransaction t, Loan l where t.loanId = l.id and l.applicationId = :a and l.tenantId = :t "
                        + "and t.type = tz.com.microfinace.loans.entities.LoanTransactionType.DISBURSEMENT and t.channel = tz.com.microfinace.loans.entities.Channel.VALUE_CHAIN", BigDecimal.class)
                .setParameter("a", applicationId).setParameter("t", tenantId).getResultStream().findFirst().orElse(null);
    }

    private UUID loanOf(UUID tenantId, UUID applicationId) {
        return entityManager.createQuery("select l.id from Loan l where l.applicationId = :a and l.tenantId = :t", UUID.class).setParameter("a", applicationId)
                .setParameter("t", tenantId).getResultStream().findFirst().orElse(null);
    }

    /** All that is still owed on the loan: principal, interest, fees and penalties of every instalment. */
    BigDecimal outstanding(UUID loanId) {
        BigDecimal v = entityManager.createQuery("select coalesce(sum(i.principalDue - i.principalPaid + i.interestDue - i.interestPaid + i.feeDue - i.feePaid + i.penaltyDue - i.penaltyPaid), 0) "
                + "from LoanInstalment i, Loan l where i.loanId = l.id and l.id = :id and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE", BigDecimal.class)
                .setParameter("id", loanId).getSingleResult();
        return v == null ? BigDecimal.ZERO : v;
    }

    private long count(String jpql, UUID id, UUID tenantId) {
        return entityManager.createQuery(jpql, Long.class).setParameter("id", id).setParameter("t", tenantId).getSingleResult();
    }

    private VcAgreement agreement(UUID id, AuthContext ctx) {
        return agreementRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Agreement not found", ResponseEnum.NOT_FOUND));
    }

    private static VcAgreement active(VcAgreement a) {
        if (a.getStatus() != VcAgreement.Status.ACTIVE) throw new AfriException("Agreement " + a.getAgreementNo() + " is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        return a;
    }

    private static String trim(String s) {
        return s == null ? null : s.length() > 300 ? s.substring(0, 300) : s;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
