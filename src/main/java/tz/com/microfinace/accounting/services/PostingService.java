package tz.com.microfinace.accounting.services;

import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.entities.Book;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Posting engine for the other packages (FR-FIN-05): savings, loans, tills and payments post each financial event here,
 * in their own transaction, so the subledger and the ledger change together.
 */
public interface PostingService {

    /**
     * @param sourceEventId idempotency key, e.g. "SAVINGS_DEPOSITED:&lt;transaction id&gt;"; posting it again returns the first entry
     * @param currency      empty = the institution's base currency
     */
    record Posting(UUID tenantId, String sourceEventId, String eventType, LocalDate businessDate, String description, String currency,
                   List<Line> lines, UUID actorId, Book book) {
        /** In every book. */
        public Posting(UUID tenantId, String sourceEventId, String eventType, LocalDate businessDate, String description, String currency,
                       List<Line> lines, UUID actorId) {
            this(tenantId, sourceEventId, eventType, businessDate, description, currency, lines, actorId, Book.ALL);
        }
    }

    /**
     * @param currency null = the posting's currency; a journal may mix currencies (BP-53) and balances in base currency
     * @param baseDebit,baseCredit null = converted at the day's rate; given only by FX revaluation
     */
    record Line(String accountCode, UUID orgUnitId, BigDecimal debit, BigDecimal credit, UUID productId, UUID customerId, String narration,
                String currency, BigDecimal baseDebit, BigDecimal baseCredit, BigDecimal taxBase) {
        public Line(String accountCode, UUID orgUnitId, BigDecimal debit, BigDecimal credit, UUID productId, UUID customerId, String narration,
                    String currency, BigDecimal baseDebit, BigDecimal baseCredit) {
            this(accountCode, orgUnitId, debit, credit, productId, customerId, narration, currency, baseDebit, baseCredit, null);
        }

        public Line(String accountCode, UUID orgUnitId, BigDecimal debit, BigDecimal credit, UUID productId, UUID customerId, String narration) {
            this(accountCode, orgUnitId, debit, credit, productId, customerId, narration, null, null, null);
        }

        /** On a tax account: the amount the tax was charged on, so the tax service records base, rate and tax (BP-57). */
        public Line withTaxBase(BigDecimal base) {
            return new Line(accountCode, orgUnitId, debit, credit, productId, customerId, narration, currency, baseDebit, baseCredit, base);
        }

        public static Line debit(String accountCode, UUID orgUnitId, BigDecimal amount) {
            return new Line(accountCode, orgUnitId, amount, null, null, null, null);
        }

        public static Line credit(String accountCode, UUID orgUnitId, BigDecimal amount) {
            return new Line(accountCode, orgUnitId, null, amount, null, null, null);
        }
    }

    /** Posts at once (no approval): balanced, active accounts, open period. */
    JournalResponse post(Posting posting);

    /**
     * Posts the mirror of an automatic entry at once, dated businessDate, when the business event itself is reversed
     * (the calling package applies its own controls). Idempotent on sourceEventId like {@link #post}.
     */
    JournalResponse reverse(UUID tenantId, UUID journalEntryId, String sourceEventId, LocalDate businessDate, String reason, UUID actorId);

    /**
     * Like {@link #post} but the entry waits for a finance manager's approval (through the journal approval endpoints),
     * e.g. the month-end provision (BP-37 step 3). Idempotent on sourceEventId.
     */
    JournalResponse submitForApproval(Posting posting);
}
