package tz.com.microfinace.accounting.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Journal lines posted before multi-currency accounting (BP-53) carry no base amounts. Every journal was then in the
 * institution's base currency, so the base amounts equal the line amounts. Entries from before separate books are in
 * every book.
 */
@Slf4j
@Component
@Order(5)
@RequiredArgsConstructor
public class BaseAmountBackfill implements ApplicationRunner {
    private final PlatformTransactionManager transactionManager;
    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public void run(ApplicationArguments args) {
        Integer n = new TransactionTemplate(transactionManager).execute(s -> entityManager.createQuery(
                "update JournalLine l set l.baseDebit = l.debit, l.baseCredit = l.credit where l.baseDebit is null or l.baseCredit is null")
                .executeUpdate());
        if (n != null && n > 0) log.info("Base-currency amounts filled in on {} journal line(s) posted before multi-currency accounting", n);
        // entries from before separate books (BP-54) are in every book
        Integer b = new TransactionTemplate(transactionManager).execute(s -> entityManager.createQuery(
                "update JournalEntry e set e.book = tz.com.microfinace.accounting.entities.Book.ALL where e.book is null").executeUpdate());
        if (b != null && b > 0) log.info("{} journal entr(ies) from before separate books marked as in every book", b);
    }
}
