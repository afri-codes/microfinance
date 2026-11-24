package tz.com.microfinace.savings.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.savings.entities.SavingsInterestAccrual;

import java.time.LocalDate;
import java.util.UUID;

@Repository
public interface SavingsInterestAccrualRepository extends JpaRepository<SavingsInterestAccrual, UUID> {
    boolean existsByAccountIdAndAccrualDate(UUID accountId, LocalDate accrualDate);
}
