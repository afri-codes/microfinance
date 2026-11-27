package tz.com.microfinace.savings.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.savings.entities.SavingsTransaction;
import tz.com.microfinace.savings.entities.TransactionStatus;
import tz.com.microfinace.savings.entities.TransactionType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Transactions that moved money are POSTED or (later) REVERSED; both count in balances, the reversal offsets the original. */
@Repository
public interface SavingsTransactionRepository extends JpaRepository<SavingsTransaction, UUID> {
    Optional<SavingsTransaction> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<SavingsTransaction> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);

    boolean existsByTenantIdAndTransactionNo(UUID tenantId, String transactionNo);

    List<SavingsTransaction> findByParentId(UUID parentId);

    List<SavingsTransaction> findByAccountIdAndStatus(UUID accountId, TransactionStatus status);

    @Query("select t from SavingsTransaction t where t.accountId = :accountId and t.status in (tz.com.microfinace.savings.entities.TransactionStatus.POSTED, tz.com.microfinace.savings.entities.TransactionStatus.REVERSED)"
            + " and t.businessDate between :from and :to order by t.businessDate, t.createdAt")
    List<SavingsTransaction> statement(@Param("accountId") UUID accountId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** Net effect (credits minus debits) of money moved after a date: balance at the end of that date = ledger balance - this. */
    @Query("select coalesce(sum(case when t.direction = tz.com.microfinace.savings.entities.Direction.CREDIT then t.amount else -t.amount end), 0)"
            + " from SavingsTransaction t where t.accountId = :accountId and t.status in (tz.com.microfinace.savings.entities.TransactionStatus.POSTED, tz.com.microfinace.savings.entities.TransactionStatus.REVERSED) and t.businessDate > :date")
    BigDecimal netAfter(@Param("accountId") UUID accountId, @Param("date") LocalDate date);

    @Query("select count(t) from SavingsTransaction t where t.accountId = :accountId and t.type = :type"
            + " and t.status in (tz.com.microfinace.savings.entities.TransactionStatus.POSTED, tz.com.microfinace.savings.entities.TransactionStatus.PENDING_APPROVAL, tz.com.microfinace.savings.entities.TransactionStatus.HELD, tz.com.microfinace.savings.entities.TransactionStatus.PENDING_PAYOUT) and t.businessDate between :from and :to")
    long count(@Param("accountId") UUID accountId, @Param("type") TransactionType type, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select coalesce(sum(t.amount), 0) from SavingsTransaction t where t.accountId = :accountId and t.type = :type"
            + " and t.status in (tz.com.microfinace.savings.entities.TransactionStatus.POSTED, tz.com.microfinace.savings.entities.TransactionStatus.PENDING_APPROVAL, tz.com.microfinace.savings.entities.TransactionStatus.HELD, tz.com.microfinace.savings.entities.TransactionStatus.PENDING_PAYOUT) and t.businessDate between :from and :to")
    BigDecimal sum(@Param("accountId") UUID accountId, @Param("type") TransactionType type, @Param("from") LocalDate from, @Param("to") LocalDate to);
}
