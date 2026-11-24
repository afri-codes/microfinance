package tz.com.microfinace.accounting.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** One debit or credit of an entry. Every line carries the branch (cost centre) it belongs to (BP-36 multi-branch). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "journal_lines",
        indexes = {@Index(name = "idx_journal_lines_entry", columnList = "entry_id"),
                @Index(name = "idx_journal_lines_account_date", columnList = "tenant_id, gl_account_id, business_date")})
public class JournalLine extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "entry_id", nullable = false)
    private UUID entryId;
    @Column(name = "line_no", nullable = false)
    private int lineNo;
    @Column(name = "gl_account_id", nullable = false)
    private UUID glAccountId;
    @Column(name = "org_unit_id", nullable = false)
    private UUID orgUnitId;
    /** The line's own currency (IAS 21: the transaction currency); a journal may mix currencies. */
    @Column(nullable = false, length = 3)
    private String currency;
    /** In the line's currency; one of debit and credit is zero (both zero on an FX revaluation line). */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal debit;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal credit;
    /** The same in the institution's base (functional) currency: journals balance, and reports add up, in these. */
    @Column(name = "base_debit", precision = 19, scale = 2)
    private BigDecimal baseDebit;
    @Column(name = "base_credit", precision = 19, scale = 2)
    private BigDecimal baseCredit;
    /** 1 line currency = fxRate base currency; null for base-currency lines. */
    @Column(name = "fx_rate", precision = 19, scale = 8)
    private BigDecimal fxRate;
    /** Copy of the entry's date, so balances are read from the lines alone. */
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    @Column(name = "product_id")
    private UUID productId;
    @Column(name = "customer_id")
    private UUID customerId;
    @Column(length = 300)
    private String narration;
    /** On a tax account line: what the tax was charged on (BP-57); null elsewhere. */
    @Column(name = "tax_base", precision = 19, scale = 4)
    private BigDecimal taxBase;
}
