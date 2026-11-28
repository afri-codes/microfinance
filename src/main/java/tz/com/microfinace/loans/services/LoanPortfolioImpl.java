package tz.com.microfinace.loans.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.LoanApplicationRepository;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.loans.repositories.LoanRepository;
import tz.com.microfinace.loans.repositories.LoanTransactionRepository;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.services.ProductCatalog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class LoanPortfolioImpl implements LoanPortfolio {
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanApplicationRepository applicationRepository;
    private final LoanTransactionRepository transactionRepository;
    private final ProductCatalog productCatalog;
    private final LoanEndOfDay endOfDay;
    private final LoanBook book;

    /** A sum from a grouped query as a decimal (null when there was nothing to add). */
    private static BigDecimal dec(Object o) {
        return o == null ? BigDecimal.ZERO : o instanceof BigDecimal b ? b : new BigDecimal(o.toString());
    }

    @Override
    @Transactional(readOnly = true)
    public List<LoanPosition> activeLoans(UUID tenantId) {
        Map<UUID, VersionResponse> versions = new HashMap<>();
        List<LoanPosition> out = new ArrayList<>();
        // schedule totals of every active loan in one grouped query (a query per loan took most of the PAR and reconciliation steps)
        Map<UUID, Object[]> totals = new HashMap<>();
        for (Object[] t : instalmentRepository.totalsByLoan(tenantId, LoanStatus.ACTIVE)) totals.put((UUID) t[0], t);
        Object[] none = {null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        for (Loan l : loanRepository.findByTenantIdAndStatus(tenantId, LoanStatus.ACTIVE)) {
            VersionResponse v = versions.computeIfAbsent(l.getProductVersionId(), id -> productCatalog.getVersion(tenantId, id));
            Object[] t = totals.getOrDefault(l.getId(), none);
            out.add(new LoanPosition(l.getId(), l.getLoanNo(), l.getBranchId(), l.getProductId(), l.getCurrency(),
                    v.getGlMappings().get(GlRole.LOAN_PORTFOLIO), v.getGlMappings().get(GlRole.INTEREST_RECEIVABLE),
                    dec(t[1]), dec(t[2]), l.getDpd(),
                    book.deferredFeeAccount(v), nz(l.getDeferredFees()).subtract(nz(l.getDeferredReleased())), l.getMaturityDate(), l.getCustomerId(),
                    v.getGlMappings().get(GlRole.INTEREST_SUSPENSE), dec(t[3]),
                    // a restructured loan is classed at least as at restructure until cured (BP-24)
                    Math.max(l.getDpd(), l.getClassificationFloorDpd() == null ? 0 : l.getClassificationFloorDpd()),
                    v.getGlMappings().get(GlRole.DEFERRED_PROFIT), l.getDeferredProfit()));
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> openItems(UUID tenantId) {
        List<String> items = new ArrayList<>();
        applicationRepository.findByTenantIdAndStatusIn(tenantId, EnumSet.of(ApplicationStatus.DISBURSEMENT_PENDING))
                .forEach(a -> items.add("disbursement of " + a.getApplicationNo() + " waits for authorisation"));
        transactionRepository.findByTenantIdAndStatus(tenantId, LoanTransactionStatus.REVERSAL_PENDING)
                .forEach(t -> items.add("reversal of loan payment " + t.getTransactionNo() + " waits for approval"));
        return items;
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> tenantsWithActiveLoans() {
        return loanRepository.findTenantsWithActiveLoans();
    }

    @Override
    public List<String> runEndOfDay(UUID tenantId, LocalDate date, UUID actorId) {
        return endOfDay.run(tenantId, date, actorId).getErrors();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LoanSummary> summary(UUID tenantId, UUID loanId) {
        return loanRepository.findByIdAndTenantId(loanId, tenantId).map(l -> {
            List<LoanInstalment> schedule = instalmentRepository.findByLoanIdOrderByNumber(l.getId());
            LoanInstalment next = schedule.stream().filter(i -> i.totalOutstanding().signum() > 0).findFirst().orElse(null);
            return new LoanSummary(l.getId(), l.getLoanNo(), l.getCustomerId(), l.getCurrency(),
                    schedule.stream().map(LoanInstalment::totalOutstanding).reduce(BigDecimal.ZERO, BigDecimal::add),
                    next == null ? null : next.getDueDate(), next == null ? null : next.totalOutstanding());
        });
    }

    @Override
    @Transactional(readOnly = true)
    public List<DueInstalment> unpaidDueOn(UUID tenantId, LocalDate dueDate) {
        List<DueInstalment> out = new ArrayList<>();
        for (Loan l : loanRepository.findByTenantIdAndStatus(tenantId, LoanStatus.ACTIVE)) {
            instalmentRepository.findByLoanIdOrderByNumber(l.getId()).stream()
                    .filter(i -> i.getDueDate().equals(dueDate) && i.totalOutstanding().signum() > 0)
                    .forEach(i -> out.add(new DueInstalment(l.getId(), l.getLoanNo(), l.getCustomerId(), l.getCurrency(), i.getDueDate(), i.totalOutstanding())));
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> loanIdByNumber(UUID tenantId, String loanNo) {
        return loanRepository.findByTenantIdAndLoanNo(tenantId, loanNo.trim().toUpperCase(Locale.ROOT)).map(Loan::getId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> activeLoansOf(UUID tenantId, UUID customerId) {
        return loanRepository.findByTenantIdAndCustomerIdAndStatus(tenantId, customerId, LoanStatus.ACTIVE).stream().map(Loan::getId).toList();
    }

    @Override
    @Transactional
    public void recordIfrs9Stages(UUID tenantId, Map<UUID, Integer> stages) {
        for (Loan l : loanRepository.findAllById(stages.keySet())) {
            if (!l.getTenantId().equals(tenantId)) continue;
            l.setIfrs9Stage(stages.get(l.getId()));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Overdue> overdueLoans(UUID tenantId) {
        List<Overdue> out = new ArrayList<>();
        java.time.LocalDate today = java.time.LocalDate.now();
        // amounts of every loan in arrears in one grouped query, not one query per loan
        Map<UUID, Object[]> totals = new HashMap<>();
        for (Object[] t : instalmentRepository.overdueTotalsByLoan(tenantId, LoanStatus.ACTIVE, today)) totals.put((UUID) t[0], t);
        for (Loan l : loanRepository.findByTenantIdAndStatus(tenantId, LoanStatus.ACTIVE)) {
            if (l.getDpd() <= 0) continue;
            Object[] t = totals.get(l.getId());
            out.add(new Overdue(l.getId(), l.getLoanNo(), l.getCustomerId(), l.getBranchId(), l.getOfficerId(), l.getCurrency(), l.getDpd(),
                    t == null ? BigDecimal.ZERO : dec(t[1]), t == null ? BigDecimal.ZERO : dec(t[2])));
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal repaidSince(UUID tenantId, UUID loanId, java.time.LocalDateTime since) {
        return transactionRepository.findByLoanIdOrderByCreatedAt(loanId).stream()
                .filter(t -> t.getTenantId().equals(tenantId) && t.getStatus() == LoanTransactionStatus.POSTED && t.getCreatedAt() != null && !t.getCreatedAt().isBefore(since)
                        && EnumSet.of(LoanTransactionType.REPAYMENT, LoanTransactionType.EARLY_SETTLEMENT, LoanTransactionType.RECOVERY).contains(t.getType()))
                .map(LoanTransaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Optional<String> status(UUID tenantId, UUID loanId) {
        return loanRepository.findByIdAndTenantId(loanId, tenantId).map(l -> l.getStatus().name());
    }

    @Override
    @Transactional(readOnly = true)
    public List<GuarantorContact> guarantors(UUID tenantId, UUID loanId) {
        return loanRepository.findByIdAndTenantId(loanId, tenantId).flatMap(l -> applicationRepository.findByIdAndTenantId(l.getApplicationId(), tenantId))
                .map(a -> a.getGuarantors().stream().filter(g -> Boolean.TRUE.equals(g.getAccepted()))
                        .map(g -> new GuarantorContact(g.getName(), g.getPhone(), g.getRelationship(), g.getGuaranteedAmount())).toList())
                .orElse(List.of());
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Map<UUID, BigDecimal> guarantorLiabilities(UUID tenantId, UUID loanId) {
        java.util.Map<UUID, BigDecimal> out = new java.util.HashMap<>();
        loanRepository.findByIdAndTenantId(loanId, tenantId).flatMap(l -> applicationRepository.findByIdAndTenantId(l.getApplicationId(), tenantId))
                .ifPresent(a -> a.getGuarantors().stream().filter(g -> Boolean.TRUE.equals(g.getAccepted()) && g.getCustomerId() != null)
                        .forEach(g -> out.merge(g.getCustomerId(), nz(g.getGuaranteedAmount()), BigDecimal::add)));
        return out;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    @Override
    @Transactional(readOnly = true)
    public List<GroupMemberLoan> groupLoans(UUID tenantId, UUID groupId, java.time.LocalDate dueBy) {
        List<GroupMemberLoan> out = new ArrayList<>();
        java.time.LocalDate today = java.time.LocalDate.now();
        for (Loan l : loanRepository.findByTenantIdAndGroupId(tenantId, groupId)) {
            List<LoanInstalment> rows = instalmentRepository.findByLoanIdOrderByNumber(l.getId());
            BigDecimal outstanding = BigDecimal.ZERO, due = BigDecimal.ZERO, overdue = BigDecimal.ZERO;
            int instalmentsDue = 0, onTime = 0;
            for (LoanInstalment i : rows) {
                outstanding = outstanding.add(i.totalOutstanding());
                if (!i.getDueDate().isAfter(dueBy)) due = due.add(i.totalOutstanding());
                if (i.getDueDate().isBefore(today)) {
                    overdue = overdue.add(i.totalOutstanding());
                    instalmentsDue++;
                    if (i.getPaidOn() != null && !i.getPaidOn().isAfter(i.getDueDate())) onTime++;
                }
            }
            BigDecimal par30 = l.getDpd() > 30 ? rows.stream().map(LoanInstalment::principalOutstanding).reduce(BigDecimal.ZERO, BigDecimal::add) : BigDecimal.ZERO;
            out.add(new GroupMemberLoan(l.getId(), l.getLoanNo(), l.getCustomerId(), l.getCurrency(), l.getStatus().name(), l.getDpd(), l.getPrincipal(),
                    outstanding, due, overdue, par30, instalmentsDue, onTime, l.getDisbursedOn(), l.getMaturityDate()));
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public List<LoanSummary> activeSummaries(UUID tenantId, java.util.Set<UUID> customerIds) {
        List<Loan> loans = loanRepository.findByTenantIdAndStatus(tenantId, LoanStatus.ACTIVE).stream().filter(l -> customerIds.contains(l.getCustomerId())).toList();
        if (loans.isEmpty()) return List.of();
        java.util.Map<UUID, List<LoanInstalment>> rows = instalmentRepository.findByLoanIdInOrderByNumber(loans.stream().map(Loan::getId).toList()).stream()
                .collect(java.util.stream.Collectors.groupingBy(LoanInstalment::getLoanId));
        List<LoanSummary> out = new ArrayList<>();
        for (Loan l : loans) {
            List<LoanInstalment> schedule = rows.getOrDefault(l.getId(), List.of());
            LoanInstalment next = schedule.stream().filter(i -> i.totalOutstanding().signum() > 0).findFirst().orElse(null);
            out.add(new LoanSummary(l.getId(), l.getLoanNo(), l.getCustomerId(), l.getCurrency(),
                    schedule.stream().map(LoanInstalment::totalOutstanding).reduce(BigDecimal.ZERO, BigDecimal::add),
                    next == null ? null : next.getDueDate(), next == null ? null : next.totalOutstanding()));
        }
        return out;
    }
}
