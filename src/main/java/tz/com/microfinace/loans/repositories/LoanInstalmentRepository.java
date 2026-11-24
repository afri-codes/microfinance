package tz.com.microfinace.loans.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.loans.entities.*;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface LoanInstalmentRepository extends JpaRepository<LoanInstalment, UUID> {
    List<LoanInstalment> findByLoanIdOrderByNumber(UUID loanId);

    List<LoanInstalment> findByLoanIdInOrderByNumber(java.util.Collection<UUID> loanIds);

    /**
     * Per loan of a tenant in a status, summed over its schedule: principal outstanding, interest recognised and
     * interest held in suspense (one query for the whole book instead of one per loan).
     */
    @org.springframework.data.jpa.repository.Query("select i.loanId, sum(i.principalDue - i.principalPaid), sum(i.interestRecognised), sum(coalesce(i.interestSuspended, 0))"
            + " from LoanInstalment i, Loan l where l.id = i.loanId and l.tenantId = :tenantId and l.status = :status group by i.loanId")
    List<Object[]> totalsByLoan(@org.springframework.data.repository.query.Param("tenantId") UUID tenantId,
                                @org.springframework.data.repository.query.Param("status") tz.com.microfinace.loans.entities.LoanStatus status);

    /** Per loan of a tenant in arrears: everything outstanding on lines due by the date, and the principal outstanding. */
    @org.springframework.data.jpa.repository.Query("select i.loanId, sum(case when i.dueDate <= :asOf then (i.principalDue - i.principalPaid) + (i.interestDue - i.interestPaid)"
            + " + (i.feeDue - i.feePaid) + (i.penaltyDue - i.penaltyPaid) else 0 end), sum(i.principalDue - i.principalPaid)"
            + " from LoanInstalment i, Loan l where l.id = i.loanId and l.tenantId = :tenantId and l.status = :status and l.dpd > 0 group by i.loanId")
    List<Object[]> overdueTotalsByLoan(@org.springframework.data.repository.query.Param("tenantId") UUID tenantId,
                                       @org.springframework.data.repository.query.Param("status") tz.com.microfinace.loans.entities.LoanStatus status,
                                       @org.springframework.data.repository.query.Param("asOf") java.time.LocalDate asOf);
}
