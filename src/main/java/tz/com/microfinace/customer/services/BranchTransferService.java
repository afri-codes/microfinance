package tz.com.microfinace.customer.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.entities.BranchTransfer;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.customer.repositories.BranchTransferRepository;
import tz.com.microfinace.customer.repositories.CustomerRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Moving a customer to another branch (BP-11). Requested with the reason, approved by someone else. On approval the
 * customer, their open savings accounts, active loans, open applications and credit lines move to the new branch, and
 * their balance-sheet balances in the ledger (loan portfolio, receivables, deposits, clearing) are moved in one journal
 * per currency: out of the old branch, into the new one. Income and expense stay with the branch that earned them.
 * Refused while money is in flight at the old branch (a withdrawal waiting for approval, a payout requested) or while
 * the customer is in a group (the group moves, not one member).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BranchTransferService {
    static final String DUE_FROM_BRANCHES = "1320", DUE_TO_BRANCHES = "2600";
    private final BranchTransferRepository transferRepository;
    private final CustomerRepository customerRepository;
    private final PostingService postingService;
    private final tz.com.microfinace.accounting.services.GlAccountDirectory glAccounts;
    @PersistenceContext
    private EntityManager entityManager;

    public record TransferRequest(UUID customerId, UUID toBranchId, UUID newOfficerId, String reason) {
    }

    record Balance(String accountCode, String currency, BigDecimal amount, BigDecimal base) {
    }

    @Transactional
    public BranchTransfer request(TransferRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.customerId() == null || r.toBranchId() == null || r.reason() == null || r.reason().isBlank()) {
            throw new AfriException("Give the customer, the new branch and the reason", ResponseEnum.VALIDATION_ERROR);
        }
        Customer c = customerRepository.findByIdAndTenantId(r.customerId(), tenantId).orElseThrow(() -> new AfriException("Customer not found", ResponseEnum.NOT_FOUND));
        if (r.toBranchId().equals(c.getBranchId())) throw new AfriException("The customer is already at that branch", ResponseEnum.VALIDATION_ERROR);
        requireOperatingBranch(tenantId, r.toBranchId());
        if (transferRepository.existsByTenantIdAndCustomerIdAndStatus(tenantId, c.getId(), BranchTransfer.Status.REQUESTED)) {
            throw new AfriException("A transfer of this customer is already waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        BranchTransfer t = new BranchTransfer();
        t.setTenantId(tenantId);
        t.setTransferNo(DocumentNumbers.next("BRT", no -> transferRepository.existsByTenantIdAndTransferNo(tenantId, no)));
        t.setCustomerId(c.getId());
        t.setFromBranchId(c.getBranchId());
        t.setToBranchId(r.toBranchId());
        t.setNewOfficerId(r.newOfficerId());
        t.setReason(r.reason().trim());
        t.setRequestedBy(ctx.userId());
        t.setCreatedBy(ctx.userId());
        return transferRepository.save(t);
    }

    @Transactional
    public BranchTransfer decide(UUID transferId, boolean approve, String comment, AuthContext ctx) {
        BranchTransfer t = transferRepository.findByIdAndTenantId(transferId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Transfer not found", ResponseEnum.NOT_FOUND));
        if (t.getStatus() != BranchTransfer.Status.REQUESTED) throw new AfriException("The transfer is " + t.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(t.getRequestedBy(), ctx.userId());
        t.setDecidedBy(ctx.userId());
        t.setDecidedAt(LocalDateTime.now());
        t.setDecisionComment(comment == null || comment.isBlank() ? null : comment.trim());
        if (!approve) {
            if (t.getDecisionComment() == null) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
            t.setStatus(BranchTransfer.Status.REJECTED);
            return transferRepository.save(t);
        }
        Customer c = customerRepository.findByIdAndTenantId(t.getCustomerId(), t.getTenantId()).orElseThrow();
        if (!t.getFromBranchId().equals(c.getBranchId())) throw new AfriException("The customer moved since the request; ask again", ResponseEnum.VALIDATION_ERROR);
        requireOperatingBranch(t.getTenantId(), t.getToBranchId());
        requireNothingInFlight(t);

        // the ledger: each balance-sheet balance of the customer at the old branch moves to the new one
        List<Balance> balances = balances(t.getTenantId(), t.getCustomerId(), t.getFromBranchId());
        List<String> journals = new ArrayList<>();
        Map<String, List<Balance>> byCurrency = new TreeMap<>();
        for (Balance b : balances) byCurrency.computeIfAbsent(b.currency(), k -> new ArrayList<>()).add(b);
        if (!balances.isEmpty()) {
            glAccounts.ensureDefaultAccount(t.getTenantId(), DUE_FROM_BRANCHES, ctx.userId());
            glAccounts.ensureDefaultAccount(t.getTenantId(), DUE_TO_BRANCHES, ctx.userId());
        }
        for (Map.Entry<String, List<Balance>> e : byCurrency.entrySet()) {
            List<PostingService.Line> lines = new ArrayList<>();
            BigDecimal net = BigDecimal.ZERO, netBase = BigDecimal.ZERO;
            for (Balance b : e.getValue()) {
                boolean debitBalance = b.amount().signum() > 0;
                BigDecimal amount = b.amount().abs(), base = b.base().abs();
                String narration = "Branch transfer " + t.getTransferNo();
                // out of the old branch (the opposite side), into the new one (the same side)
                lines.add(new PostingService.Line(b.accountCode(), t.getFromBranchId(), debitBalance ? null : amount, debitBalance ? amount : null, null, t.getCustomerId(),
                        narration, e.getKey(), debitBalance ? null : base, debitBalance ? base : null));
                lines.add(new PostingService.Line(b.accountCode(), t.getToBranchId(), debitBalance ? amount : null, debitBalance ? null : amount, null, t.getCustomerId(),
                        narration, e.getKey(), debitBalance ? base : null, debitBalance ? null : base));
                net = net.add(b.amount());
                netBase = netBase.add(b.base());
            }
            // each branch balances on its own (BP-36): the old branch is owed what it handed over net, the new one owes it; they net at head office.
            // These lines carry no customer, so a later transfer of the customer never picks them up as the customer's own balances
            if (net.signum() != 0) {
                BigDecimal amount = net.abs(), base = netBase.abs();
                String narration = "Branch transfer " + t.getTransferNo() + " between branches";
                if (net.signum() > 0) { // the old branch gave up more assets than liabilities
                    lines.add(new PostingService.Line(DUE_FROM_BRANCHES, t.getFromBranchId(), amount, null, null, null, narration, e.getKey(), base, null));
                    lines.add(new PostingService.Line(DUE_TO_BRANCHES, t.getToBranchId(), null, amount, null, null, narration, e.getKey(), null, base));
                } else {
                    lines.add(new PostingService.Line(DUE_TO_BRANCHES, t.getFromBranchId(), null, amount, null, null, narration, e.getKey(), null, base));
                    lines.add(new PostingService.Line(DUE_FROM_BRANCHES, t.getToBranchId(), amount, null, null, null, narration, e.getKey(), base, null));
                }
            }
            journals.add(postingService.post(new PostingService.Posting(t.getTenantId(), "BRANCH_TRANSFER:" + t.getId() + ":" + e.getKey(), "CUSTOMER_BRANCH_TRANSFER",
                    LocalDate.now(), "Customer " + c.getCustomerNo() + " moved to another branch (" + t.getTransferNo() + ")", e.getKey(), lines, ctx.userId())).getId().toString());
        }

        // the records
        int savings = update("update SavingsAccount s set s.branchId = :to where s.tenantId = :t and s.customerId = :c and s.branchId = :from"
                + " and s.status <> tz.com.microfinace.savings.entities.SavingsAccountStatus.CLOSED", t);
        int loans = update("update Loan l set l.branchId = :to where l.tenantId = :t and l.customerId = :c and l.branchId = :from"
                + " and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE", t);
        int applications = update("update LoanApplication a set a.branchId = :to where a.tenantId = :t and a.customerId = :c and a.branchId = :from"
                + " and a.status in (tz.com.microfinace.loans.entities.ApplicationStatus.DRAFT, tz.com.microfinace.loans.entities.ApplicationStatus.SUBMITTED,"
                + " tz.com.microfinace.loans.entities.ApplicationStatus.RECOMMENDED, tz.com.microfinace.loans.entities.ApplicationStatus.APPROVED,"
                + " tz.com.microfinace.loans.entities.ApplicationStatus.ACCEPTED)", t);
        int lines = update("update CreditLine x set x.branchId = :to where x.tenantId = :t and x.customerId = :c and x.branchId = :from"
                + " and x.status in (tz.com.microfinace.creditLines.entities.CreditLine.Status.ACTIVE, tz.com.microfinace.creditLines.entities.CreditLine.Status.FROZEN,"
                + " tz.com.microfinace.creditLines.entities.CreditLine.Status.PROPOSED)", t);
        c.setBranchId(t.getToBranchId());
        if (t.getNewOfficerId() != null) c.setOfficerId(t.getNewOfficerId());
        customerRepository.save(c);

        t.setMoved(savings + " savings, " + loans + " loan(s), " + applications + " application(s), " + lines + " credit line(s); " + balances.size() + " ledger balance(s)");
        t.setJournalEntryIds(journals.isEmpty() ? null : String.join(",", journals));
        t.setStatus(BranchTransfer.Status.COMPLETED);
        log.info("BRANCH_TRANSFER {} of {}: {}", t.getTransferNo(), c.getCustomerNo(), t.getMoved());
        return transferRepository.save(t);
    }

    @Transactional(readOnly = true)
    public List<BranchTransfer> transfers(AuthContext ctx) {
        return transferRepository.findTop200ByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    /** The customer's non-zero balance-sheet balances at the branch: debit minus credit, in the line currency and in base. */
    List<Balance> balances(UUID tenantId, UUID customerId, UUID branchId) {
        List<Object[]> rows = entityManager.createQuery("select g.code, l.currency, sum(coalesce(l.debit, 0) - coalesce(l.credit, 0)),"
                        + " sum(coalesce(l.baseDebit, l.debit, 0) - coalesce(l.baseCredit, l.credit, 0))"
                        + " from JournalLine l, GlAccount g where l.glAccountId = g.id and l.tenantId = :t and l.customerId = :c and l.orgUnitId = :b"
                        + " and g.type in (tz.com.microfinace.accounting.entities.AccountType.ASSET, tz.com.microfinace.accounting.entities.AccountType.LIABILITY)"
                        + " group by g.code, l.currency order by g.code", Object[].class)
                .setParameter("t", tenantId).setParameter("c", customerId).setParameter("b", branchId).getResultList();
        List<Balance> out = new ArrayList<>();
        for (Object[] r : rows) {
            BigDecimal amount = (BigDecimal) r[2];
            if (amount == null || amount.signum() == 0) continue;
            out.add(new Balance((String) r[0], (String) r[1], amount, r[3] == null ? amount : (BigDecimal) r[3]));
        }
        return out;
    }

    private void requireNothingInFlight(BranchTransfer t) {
        Long pendingWithdrawals = entityManager.createQuery("select count(x) from SavingsTransaction x, SavingsAccount s where x.accountId = s.id and s.tenantId = :t"
                        + " and s.customerId = :c and x.status = tz.com.microfinace.savings.entities.TransactionStatus.PENDING_APPROVAL", Long.class)
                .setParameter("t", t.getTenantId()).setParameter("c", t.getCustomerId()).getSingleResult();
        if (pendingWithdrawals > 0) throw new AfriException("A withdrawal is waiting for approval at the old branch; decide it first", ResponseEnum.VALIDATION_ERROR);
        Long payouts = entityManager.createQuery("select count(a) from LoanApplication a where a.tenantId = :t and a.customerId = :c"
                        + " and a.status = tz.com.microfinace.loans.entities.ApplicationStatus.DISBURSEMENT_PENDING", Long.class)
                .setParameter("t", t.getTenantId()).setParameter("c", t.getCustomerId()).getSingleResult();
        if (payouts > 0) throw new AfriException("A loan payout is waiting at the old branch; complete it first", ResponseEnum.VALIDATION_ERROR);
        Long groups = entityManager.createQuery("select count(m) from GroupMember m where m.tenantId = :t and m.customerId = :c and m.leftOn is null", Long.class)
                .setParameter("t", t.getTenantId()).setParameter("c", t.getCustomerId()).getSingleResult();
        if (groups > 0) throw new AfriException("The customer is a member of a group; the group's members stay with its branch", ResponseEnum.VALIDATION_ERROR);
    }

    private void requireOperatingBranch(UUID tenantId, UUID branchId) {
        Long n = entityManager.createQuery("select count(o) from OrgUnit o where o.id = :id and o.tenantId = :t and o.status = tz.com.microfinace.fieldOps.entities.OrgUnitStatus.ACTIVE"
                + " and o.type in (tz.com.microfinace.fieldOps.entities.OrgUnitType.BRANCH, tz.com.microfinace.fieldOps.entities.OrgUnitType.SERVICE_CENTRE)", Long.class)
                .setParameter("id", branchId).setParameter("t", tenantId).getSingleResult();
        if (n == 0) throw new AfriException("Choose an open branch or service centre", ResponseEnum.VALIDATION_ERROR);
    }

    private int update(String jpql, BranchTransfer t) {
        return entityManager.createQuery(jpql).setParameter("to", t.getToBranchId()).setParameter("t", t.getTenantId()).setParameter("c", t.getCustomerId())
                .setParameter("from", t.getFromBranchId()).executeUpdate();
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
