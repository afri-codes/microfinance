package tz.com.microfinace.islamicFinance.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.LedgerBalances;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.islamicFinance.entities.CharityDistribution;
import tz.com.microfinace.islamicFinance.entities.MurabahaContract;
import tz.com.microfinace.islamicFinance.repositories.CharityDistributionRepository;
import tz.com.microfinace.islamicFinance.repositories.MurabahaContractRepository;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.IslamicFinanceGate;
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanEvent;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.IslamicContractType;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.product.services.ScheduleCalculator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Islamic finance (BP-67, FR-PRD-09). A Murabaha runs in five steps: quotation (cost and the disclosed profit fixed), the
 * customer's promise to purchase (wa'd), the institution buying the asset and taking possession (Dr assets bought for
 * sale; Cr bank, recorded by one person and approved by another), the sale to the customer through the loan engine's
 * ISLAMIC_ASSET channel (the asset leaves the books and the receivable becomes the sale price, the unearned profit
 * deferred), then instalments. Late charges on Islamic financing are paid into the charity fund, never income, and given
 * away by two people.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IslamicFinance implements IslamicFinanceGate, SubledgerSource {
    /** Default charity fund account (2730); products map their own under CHARITY_FUND. */
    public static final String CHARITY_FUND = "2730";
    static final List<String> DEFAULT_ACCOUNTS = List.of("1270", "1275", "1276", LoanBook.MURABAHA_ASSETS, CHARITY_FUND, "4160");
    private static final Set<String> OPEN_APPLICATION = Set.of("DRAFT", "SUBMITTED", "RECOMMENDED", "APPROVED", "ACCEPTED");

    private final MurabahaContractRepository contractRepository;
    private final CharityDistributionRepository distributionRepository;
    private final LoanApplicationService applications;
    private final ProductCatalog productCatalog;
    private final LoanBook loanBook;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final LedgerBalances ledgerBalances;
    private final ReportService reportService;
    private final ApplicationEventPublisher eventPublisher;
    @PersistenceContext
    private EntityManager entityManager;

    public record QuoteRequest(UUID applicationId, String assetDescription, String supplierName, String supplierAccount, String quotationRef,
                               UUID quotationFileId, BigDecimal profitAmount) {
    }

    public record PurchaseRequest(String invoiceRef, UUID fileId, MurabahaContract.Possession possession) {
    }

    public record DistributionRequest(BigDecimal amount, String beneficiary, String purpose, UUID branchId) {
    }

    /** The contract with what the customer still owes on it: the receivable at the sale price, and the profit not yet earned. */
    public record ContractView(MurabahaContract contract, Map<String, Object> position) {
    }

    /** Ownership of a Murabaha asset passed to the institution (BP-67 step 4). */
    public record AssetTransferred(UUID tenantId, UUID contractId, String contractNo, BigDecimal cost, UUID actorId) {
    }

    // ---------------------------------------------------------------- Murabaha lifecycle

    /** Step 2: the supplier's quotation is in; cost (the application amount) and profit (from its schedule) are fixed here. */
    @Transactional
    public MurabahaContract quote(QuoteRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.applicationId() == null || blank(r.assetDescription()) || blank(r.supplierName()) || blank(r.quotationRef()) || r.quotationFileId() == null) {
            throw new AfriException("Give the application, the asset, the supplier, and the supplier's quotation (reference and file)", ResponseEnum.VALIDATION_ERROR);
        }
        requireFile(tenantId, r.quotationFileId());
        Object[] app = entityManager.createQuery("select a.customerId, a.branchId, a.currency, a.amount, a.tenure, a.status, a.productVersionId, a.applicationNo "
                        + "from LoanApplication a where a.id = :id and a.tenantId = :t", Object[].class)
                .setParameter("id", r.applicationId()).setParameter("t", tenantId).getResultStream().findFirst()
                .orElseThrow(() -> new AfriException("Loan application not found", ResponseEnum.NOT_FOUND));
        if (!OPEN_APPLICATION.contains(String.valueOf(app[5]))) throw new AfriException("The application is " + app[5], ResponseEnum.VALIDATION_ERROR);
        VersionResponse v = productCatalog.getVersion(tenantId, (UUID) app[6]);
        IslamicContractType type = LoanBook.islamic(v);
        if (type == null || !type.assetBased()) {
            throw new AfriException("Product " + v.getProductCode() + " is not an asset-based Islamic product (Murabaha, Ijara, Musharakah)", ResponseEnum.VALIDATION_ERROR);
        }
        contractRepository.findFirstByTenantIdAndApplicationIdAndStatusNot(tenantId, r.applicationId(), MurabahaContract.Status.CANCELLED).ifPresent(c -> {
            throw new AfriException("Application already has Murabaha contract " + c.getContractNo(), ResponseEnum.VALIDATION_ERROR);
        });
        ScheduleCalculator.Schedule s = applications.schedulePreview(r.applicationId(), ctx);
        BigDecimal cost = (BigDecimal) app[3];
        BigDecimal profit = s.totalInterest();
        if (r.profitAmount() != null && r.profitAmount().compareTo(profit) != 0) {
            throw new AfriException("The application's terms give a profit of " + profit.toPlainString() + ", not " + r.profitAmount().toPlainString()
                    + "; adjust the application's profit rate or tenure first", ResponseEnum.VALIDATION_ERROR);
        }
        for (String code : DEFAULT_ACCOUNTS) glAccounts.ensureDefaultAccount(tenantId, code, ctx.userId()); // older charts
        MurabahaContract c = new MurabahaContract();
        c.setTenantId(tenantId);
        c.setContractNo(DocumentNumbers.next("MC", no -> contractRepository.existsByTenantIdAndContractNo(tenantId, no)));
        c.setContractType(type);
        c.setApplicationId(r.applicationId());
        c.setApplicationNo((String) app[7]);
        c.setCustomerId((UUID) app[0]);
        c.setBranchId((UUID) app[1]);
        c.setCurrency((String) app[2]);
        c.setAssetDescription(r.assetDescription().trim());
        c.setSupplierName(r.supplierName().trim());
        c.setSupplierAccount(blank(r.supplierAccount()) ? null : r.supplierAccount().trim());
        c.setQuotationRef(r.quotationRef().trim());
        c.setQuotationFileId(r.quotationFileId());
        c.setCostPrice(cost);
        c.setProfitAmount(profit);
        c.setSalePrice(cost.add(profit));
        c.setInstalments(s.lines().size());
        c.setCreatedBy(ctx.userId());
        return contractRepository.save(c);
    }

    /** Step 3: the customer's signed promise to purchase (wa'd). */
    @Transactional
    public MurabahaContract promise(UUID id, UUID fileId, AuthContext ctx) {
        MurabahaContract c = find(id, ctx);
        requireStatus(c, MurabahaContract.Status.QUOTED);
        if (fileId == null) throw new AfriException("Attach the customer's signed promise to purchase", ResponseEnum.VALIDATION_ERROR);
        requireFile(c.getTenantId(), fileId);
        c.setPromiseFileId(fileId);
        c.setPromiseSignedOn(LocalDate.now());
        c.setStatus(MurabahaContract.Status.PROMISED);
        return contractRepository.save(c);
    }

    /** Step 4a: the institution bought the asset (supplier's invoice, delivery or title document); a second person approves. */
    @Transactional
    public MurabahaContract recordPurchase(UUID id, PurchaseRequest r, AuthContext ctx) {
        MurabahaContract c = find(id, ctx);
        requireStatus(c, MurabahaContract.Status.PROMISED);
        if (r == null || blank(r.invoiceRef()) || r.fileId() == null || r.possession() == null) {
            throw new AfriException("Give the supplier's invoice reference, the invoice with the delivery or title document, and how the institution holds the asset "
                    + "(ACTUAL or CONSTRUCTIVE possession)", ResponseEnum.VALIDATION_ERROR);
        }
        requireFile(c.getTenantId(), r.fileId());
        c.setPurchaseInvoiceRef(r.invoiceRef().trim());
        c.setPurchaseFileId(r.fileId());
        c.setPossession(r.possession());
        c.setPurchaseRecordedBy(ctx.userId());
        c.setStatus(MurabahaContract.Status.PURCHASE_PENDING);
        return contractRepository.save(c);
    }

    /** Step 4b: approved and paid by someone else: Dr assets bought for Murabaha sale; Cr bank. The institution now owns it. */
    @Transactional
    public MurabahaContract approvePurchase(UUID id, String bankReference, AuthContext ctx) {
        MurabahaContract c = find(id, ctx);
        requireStatus(c, MurabahaContract.Status.PURCHASE_PENDING);
        AccessChangeRequest.requireDifferent(c.getPurchaseRecordedBy(), ctx.userId());
        if (blank(bankReference)) throw new AfriException("Give the bank transfer reference of the payment to the supplier", ResponseEnum.VALIDATION_ERROR);
        glAccounts.ensureDefaultAccount(c.getTenantId(), LoanBook.MURABAHA_ASSETS, ctx.userId());
        String bank = loanBook.channel(c.getTenantId(), c.getBranchId(), Channel.BANK, ctx.userId(), false, c.getCostPrice(), c.getCurrency()).accountCode();
        UUID entry = postingService.post(new PostingService.Posting(c.getTenantId(), "MURABAHA_ASSET_BOUGHT:" + c.getId(), "MURABAHA_ASSET_BOUGHT", LocalDate.now(),
                "Bought from " + c.getSupplierName() + " for Murabaha " + c.getContractNo() + " (" + c.getPurchaseInvoiceRef() + ", " + bankReference.trim() + ")",
                c.getCurrency(), List.of(PostingService.Line.debit(LoanBook.MURABAHA_ASSETS, c.getBranchId(), c.getCostPrice()),
                PostingService.Line.credit(bank, c.getBranchId(), c.getCostPrice())), ctx.userId())).getId();
        c.setPurchaseApprovedBy(ctx.userId());
        c.setPurchaseBankRef(bankReference.trim());
        c.setPurchasedOn(LocalDate.now());
        c.setPurchaseJournalId(entry);
        c.setOwner(MurabahaContract.Owner.INSTITUTION);
        c.setStatus(MurabahaContract.Status.ASSET_OWNED);
        c = contractRepository.save(c);
        eventPublisher.publishEvent(new AssetTransferred(c.getTenantId(), c.getId(), c.getContractNo(), c.getCostPrice(), ctx.userId()));
        log.info("ASSET_TRANSFERRED: {} owns the asset of Murabaha {} ({})", c.getTenantId(), c.getContractNo(), c.getCostPrice());
        return c;
    }

    /** Only before the institution owns the asset: after that it has to be sold, to this customer or elsewhere. */
    @Transactional
    public MurabahaContract cancel(UUID id, String reason, AuthContext ctx) {
        MurabahaContract c = find(id, ctx);
        if (!EnumSet.of(MurabahaContract.Status.QUOTED, MurabahaContract.Status.PROMISED, MurabahaContract.Status.PURCHASE_PENDING).contains(c.getStatus())) {
            throw new AfriException("Murabaha " + c.getContractNo() + " is " + c.getStatus() + " and cannot be cancelled", ResponseEnum.VALIDATION_ERROR);
        }
        if (blank(reason)) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        c.setCancelReason(reason.trim());
        c.setStatus(MurabahaContract.Status.CANCELLED);
        return contractRepository.save(c);
    }

    @Override
    @Transactional(readOnly = true)
    public void requireSaleReady(UUID tenantId, UUID applicationId, String contractNo, BigDecimal cost, BigDecimal profit) {
        MurabahaContract c = contractRepository.findFirstByTenantIdAndApplicationIdAndStatusNot(tenantId, applicationId, MurabahaContract.Status.CANCELLED)
                .orElseThrow(() -> new AfriException("The application has no Murabaha contract", ResponseEnum.VALIDATION_ERROR));
        if (contractNo == null || !contractNo.equalsIgnoreCase(c.getContractNo())) {
            throw new AfriException("Reference the application's Murabaha contract " + c.getContractNo(), ResponseEnum.VALIDATION_ERROR);
        }
        if (c.getStatus() != MurabahaContract.Status.ASSET_OWNED) {
            throw new AfriException("The institution must own the asset before selling it: " + c.getContractNo() + " is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        if (cost.compareTo(c.getCostPrice()) != 0 || profit.compareTo(c.getProfitAmount()) != 0) {
            throw new AfriException("The sale must be at the contract's cost " + c.getCostPrice().toPlainString() + " and fixed profit " + c.getProfitAmount().toPlainString()
                    + "; the application now gives " + cost.toPlainString() + " and " + profit.toPlainString(), ResponseEnum.VALIDATION_ERROR);
        }
    }

    @Override
    @Transactional
    public void sold(UUID tenantId, UUID applicationId, UUID loanId, String loanNo, LocalDate on, UUID actorId) {
        MurabahaContract c = contractRepository.findFirstByTenantIdAndApplicationIdAndStatusNot(tenantId, applicationId, MurabahaContract.Status.CANCELLED).orElseThrow();
        c.setLoanId(loanId);
        c.setLoanNo(loanNo);
        c.setSoldOn(on);
        c.setOwner(MurabahaContract.Owner.CUSTOMER);
        c.setStatus(MurabahaContract.Status.SOLD);
        contractRepository.save(c);
    }

    /** The financing ended (paid, written off, cancelled in cooling-off): the contract closes. */
    @EventListener
    @Transactional
    public void on(LoanEvent e) {
        if (e.type() != LoanEvent.Type.LOAN_FULLY_PAID && e.type() != LoanEvent.Type.LOAN_CLOSED && e.type() != LoanEvent.Type.LOAN_WRITTEN_OFF
                && e.type() != LoanEvent.Type.LOAN_CANCELLED_COOLING_OFF) return;
        contractRepository.findFirstByTenantIdAndLoanId(e.tenantId(), e.id()).filter(c -> c.getStatus() == MurabahaContract.Status.SOLD).ifPresent(c -> {
            c.setStatus(MurabahaContract.Status.CLOSED);
            c.setClosedOn(LocalDate.now());
            // Ijara and Musharakah: once every rental and unit is paid, the asset (or the institution's remaining share) passes
            // to the customer; cancelled or written off, it stays with the institution
            if (c.getContractType() != null && c.getContractType() != IslamicContractType.MURABAHA && e.type() == LoanEvent.Type.LOAN_FULLY_PAID) {
                c.setOwnershipTransferredOn(LocalDate.now());
                log.info("OWNERSHIP_TRANSFERRED {} contract {} to the customer", c.getContractType(), c.getContractNo());
            }
            contractRepository.save(c);
        });
    }

    @Transactional(readOnly = true)
    public List<MurabahaContract> contracts(MurabahaContract.Status status, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return status == null ? contractRepository.findByTenantIdOrderByCreatedAtDesc(tenantId) : contractRepository.findByTenantIdAndStatusOrderByCreatedAtDesc(tenantId, status);
    }

    @Transactional(readOnly = true)
    public ContractView get(UUID id, AuthContext ctx) {
        MurabahaContract c = find(id, ctx);
        Map<String, Object> position = new LinkedHashMap<>();
        position.put("costPrice", c.getCostPrice());
        position.put("profit", c.getProfitAmount());
        position.put("salePrice", c.getSalePrice());
        if (c.getLoanId() != null) {
            Object[] owed = entityManager.createQuery("select coalesce(sum(i.principalDue - i.principalPaid), 0), coalesce(sum(i.interestDue - i.interestPaid), 0), "
                            + "coalesce(sum(i.penaltyPaid), 0) from LoanInstalment i where i.loanId = :l", Object[].class)
                    .setParameter("l", c.getLoanId()).getSingleResult();
            BigDecimal cost = (BigDecimal) owed[0], profit = (BigDecimal) owed[1];
            Object[] loan = entityManager.createQuery("select l.deferredProfit, l.status, l.dpd from Loan l where l.id = :l", Object[].class)
                    .setParameter("l", c.getLoanId()).getSingleResult();
            BigDecimal deferred = loan[0] == null ? BigDecimal.ZERO : (BigDecimal) loan[0];
            position.put("receivable", cost.add(profit));
            position.put("costOutstanding", cost);
            position.put("profitOutstanding", profit);
            position.put("profitDeferred", deferred);
            position.put("profitEarned", c.getProfitAmount().subtract(deferred));
            position.put("lateChargesToCharity", owed[2]);
            position.put("loanStatus", loan[1]);
            position.put("dpd", loan[2]);
        }
        return new ContractView(c, position);
    }

    // ---------------------------------------------------------------- the charity fund (BP-67 step 8)

    @Transactional(readOnly = true)
    public Map<String, Object> charityFund(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        List<CharityDistribution> rows = distributionRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("account", CHARITY_FUND);
        out.put("balance", ledgerBalances.balance(tenantId, CHARITY_FUND, null).negate());
        out.put("proposed", rows.stream().filter(d -> d.getStatus() == CharityDistribution.Status.PROPOSED).map(CharityDistribution::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        out.put("paid", rows.stream().filter(d -> d.getStatus() == CharityDistribution.Status.PAID).map(CharityDistribution::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        out.put("distributions", rows);
        return out;
    }

    @Transactional
    public CharityDistribution proposeDistribution(DistributionRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.amount() == null || r.amount().signum() <= 0 || blank(r.beneficiary()) || blank(r.purpose())) {
            throw new AfriException("Give the amount, the beneficiary (a registered charity or cause) and the purpose", ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal available = available(tenantId);
        if (r.amount().compareTo(available) > 0) {
            throw new AfriException("The charity fund holds " + available.toPlainString() + " not already proposed for distribution", ResponseEnum.VALIDATION_ERROR);
        }
        CharityDistribution d = new CharityDistribution();
        d.setTenantId(tenantId);
        d.setDistributionNo(DocumentNumbers.next("CD", no -> distributionRepository.existsByTenantIdAndDistributionNo(tenantId, no)));
        d.setAmount(r.amount());
        d.setBeneficiary(r.beneficiary().trim());
        d.setPurpose(r.purpose().trim());
        d.setBranchId(r.branchId());
        d.setProposedBy(ctx.userId());
        d.setCreatedBy(ctx.userId());
        return distributionRepository.save(d);
    }

    /** By someone other than the proposer (the Sharia compliance officer): Dr charity fund; Cr bank. */
    @Transactional
    public CharityDistribution decideDistribution(UUID id, boolean approve, String bankReference, String comment, AuthContext ctx) {
        CharityDistribution d = distributionRepository.findByIdAndTenantId(id, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Distribution not found", ResponseEnum.NOT_FOUND));
        if (d.getStatus() != CharityDistribution.Status.PROPOSED) throw new AfriException("The distribution is " + d.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(d.getProposedBy(), ctx.userId());
        d.setDecidedBy(ctx.userId());
        d.setDecidedAt(LocalDateTime.now());
        d.setDecisionComment(blank(comment) ? null : comment.trim());
        if (!approve) {
            d.setStatus(CharityDistribution.Status.REJECTED);
            return distributionRepository.save(d);
        }
        if (blank(bankReference)) throw new AfriException("Give the bank transfer reference of the payment to the beneficiary", ResponseEnum.VALIDATION_ERROR);
        BigDecimal held = ledgerBalances.balance(d.getTenantId(), CHARITY_FUND, null).negate();
        if (d.getAmount().compareTo(held) > 0) throw new AfriException("The charity fund holds only " + held.toPlainString(), ResponseEnum.VALIDATION_ERROR);
        String currency = reportService.baseCurrency(d.getTenantId());
        String bank = loanBook.channel(d.getTenantId(), d.getBranchId(), Channel.BANK, ctx.userId(), false, d.getAmount(), currency).accountCode();
        d.setJournalEntryId(postingService.post(new PostingService.Posting(d.getTenantId(), "CHARITY_DISTRIBUTED:" + d.getId(), "CHARITY_DISTRIBUTED", LocalDate.now(),
                "Charity fund given to " + d.getBeneficiary() + " (" + d.getDistributionNo() + ", " + bankReference.trim() + ")", currency,
                List.of(PostingService.Line.debit(CHARITY_FUND, d.getBranchId(), d.getAmount()), PostingService.Line.credit(bank, d.getBranchId(), d.getAmount())),
                ctx.userId())).getId());
        d.setBankReference(bankReference.trim());
        d.setStatus(CharityDistribution.Status.PAID);
        return distributionRepository.save(d);
    }

    private BigDecimal available(UUID tenantId) {
        BigDecimal proposed = distributionRepository.findByTenantIdOrderByCreatedAtDesc(tenantId).stream()
                .filter(d -> d.getStatus() == CharityDistribution.Status.PROPOSED).map(CharityDistribution::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return ledgerBalances.balance(tenantId, CHARITY_FUND, null).negate().subtract(proposed);
    }

    // ---------------------------------------------------------------- reconciliation: assets bought and not yet sold

    @Override
    public String name() {
        return "Assets bought for Murabaha sale";
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (MurabahaContract c : contractRepository.findByTenantIdAndStatusIn(tenantId, EnumSet.of(MurabahaContract.Status.ASSET_OWNED))) {
            out.merge(LoanBook.MURABAHA_ASSETS + "|" + c.getCurrency(), c.getCostPrice(), BigDecimal::add);
        }
        return out;
    }

    @Override
    public boolean debitNormal() {
        return true;
    }

    // ---------------------------------------------------------------- helpers

    private MurabahaContract find(UUID id, AuthContext ctx) {
        return contractRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Murabaha contract not found", ResponseEnum.NOT_FOUND));
    }

    private static void requireStatus(MurabahaContract c, MurabahaContract.Status status) {
        if (c.getStatus() != status) throw new AfriException("Murabaha " + c.getContractNo() + " is " + c.getStatus() + ", not " + status, ResponseEnum.VALIDATION_ERROR);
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
