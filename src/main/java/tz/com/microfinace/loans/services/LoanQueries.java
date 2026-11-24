package tz.com.microfinace.loans.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.loans.dto.InstalmentResponse;
import tz.com.microfinace.loans.dto.LoanResponse;
import tz.com.microfinace.loans.dto.LoanTransactionResponse;
import tz.com.microfinace.loans.entities.Loan;
import tz.com.microfinace.loans.entities.LoanInstalment;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.loans.repositories.LoanTransactionRepository;
import tz.com.microfinace.product.services.ProductCatalog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;

/** Builds the loan view with its balances (the schedule's unpaid amounts). */
@Component
@RequiredArgsConstructor
public class LoanQueries {
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanTransactionRepository transactionRepository;
    private final ProductCatalog productCatalog;

    public LoanResponse response(Loan l, boolean detailed) {
        List<LoanInstalment> schedule = instalmentRepository.findByLoanIdOrderByNumber(l.getId());
        LocalDate today = LocalDate.now();
        LoanInstalment next = schedule.stream().filter(i -> i.totalOutstanding().signum() > 0 && !i.getDueDate().isBefore(today)).findFirst().orElse(null);
        BigDecimal overdue = schedule.stream().filter(i -> i.getDueDate().isBefore(today)).map(LoanInstalment::totalOutstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new LoanResponse(l.getId(), l.getLoanNo(), l.getApplicationId(), l.getCustomerId(), l.getProductId(),
                productCatalog.getVersion(l.getTenantId(), l.getProductVersionId()).getProductName(), l.getBranchId(), l.getOfficerId(), l.getCurrency(),
                l.getPrincipal(), l.getRate(), l.getInterestMethod(), l.getFrequency(), l.getTenure(), l.getApr(), l.getDisbursedOn(), l.getMaturityDate(),
                l.getStatus(), l.getDpd(), l.getLoanCycle(), sum(schedule, LoanInstalment::principalOutstanding), sum(schedule, LoanInstalment::interestOutstanding),
                sum(schedule, LoanInstalment::feeOutstanding), sum(schedule, LoanInstalment::penaltyOutstanding), sum(schedule, LoanInstalment::totalOutstanding),
                overdue, next == null ? null : next.getDueDate(), next == null ? null : next.totalOutstanding(), l.getCloseReason(), l.getClosedOn(),
                detailed ? schedule.stream().map(InstalmentResponse::from).toList() : null,
                detailed ? transactionRepository.findByLoanIdOrderByCreatedAt(l.getId()).stream().map(LoanTransactionResponse::from).toList() : null,
                Boolean.TRUE.equals(l.getRestructured()), l.getRestructureCount(), l.getClassificationFloorDpd(), l.getScheduleVersion(), l.getCoolingOffUntil());
    }

    private static BigDecimal sum(List<LoanInstalment> schedule, Function<LoanInstalment, BigDecimal> part) {
        return schedule.stream().map(part).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
