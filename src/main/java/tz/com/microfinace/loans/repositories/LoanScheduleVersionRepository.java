package tz.com.microfinace.loans.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.loans.entities.LoanScheduleVersion;

import java.util.List;
import java.util.UUID;

public interface LoanScheduleVersionRepository extends JpaRepository<LoanScheduleVersion, UUID> {
    List<LoanScheduleVersion> findByLoanIdOrderByVersionNo(UUID loanId);
}
