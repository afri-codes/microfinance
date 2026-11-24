package tz.com.microfinace.accounting.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.accounting.entities.JournalLine;
import tz.com.microfinace.accounting.entities.JournalSource;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Only lines of POSTED entries count towards balances. */
@Repository
public interface JournalLineRepository extends JpaRepository<JournalLine, UUID> {
    List<JournalLine> findByEntryIdOrderByLineNo(UUID entryId);

    boolean existsByGlAccountId(UUID glAccountId);

    /**
     * Totals per account, branch and currency (base and line currency) for business dates from..to, for the given
     * sources, of the entries in the given books (a report reads {@link Book#view}).
     */
    @Query("select new tz.com.microfinace.accounting.repositories.AccountTotals(l.glAccountId, l.orgUnitId, l.currency, sum(l.baseDebit),"
            + " sum(l.baseCredit), sum(l.debit), sum(l.credit))"
            + " from JournalLine l, JournalEntry e where l.entryId = e.id and e.status = tz.com.microfinace.accounting.entities.JournalStatus.POSTED"
            + " and l.tenantId = :tenantId and l.businessDate between :from and :to and e.source in :sources and e.book in :books"
            + " and (:orgUnitId is null or l.orgUnitId = :orgUnitId)"
            + " group by l.glAccountId, l.orgUnitId, l.currency")
    List<AccountTotals> totals(@Param("tenantId") UUID tenantId, @Param("from") LocalDate from, @Param("to") LocalDate to,
                               @Param("sources") Collection<JournalSource> sources, @Param("orgUnitId") UUID orgUnitId,
                               @Param("books") Collection<Book> books);

    /** Posted lines of one account in a date range, in posting order, with their entry. */
    @Query("select l, e from JournalLine l, JournalEntry e where l.entryId = e.id"
            + " and e.status = tz.com.microfinace.accounting.entities.JournalStatus.POSTED and l.tenantId = :tenantId"
            + " and l.glAccountId = :accountId and l.businessDate between :from and :to and e.book in :books"
            + " and (:orgUnitId is null or l.orgUnitId = :orgUnitId)"
            + " order by l.businessDate, e.postedAt, l.lineNo")
    List<Object[]> statementLines(@Param("tenantId") UUID tenantId, @Param("accountId") UUID accountId, @Param("from") LocalDate from,
                                  @Param("to") LocalDate to, @Param("orgUnitId") UUID orgUnitId,
                                  @Param("books") Collection<Book> books);
}
