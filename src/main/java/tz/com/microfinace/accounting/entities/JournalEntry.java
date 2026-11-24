package tz.com.microfinace.accounting.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A balanced journal entry (BP-36). The source event id makes automatic postings idempotent: posting the same event twice
 * returns the first entry. createdBy is the maker (or the actor of the business event).
 */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "journal_entries",
        uniqueConstraints = {@UniqueConstraint(name = "uq_journal_entries_no", columnNames = {"tenant_id", "entry_no"}),
                @UniqueConstraint(name = "uq_journal_entries_event", columnNames = {"tenant_id", "source_event_id"})},
        indexes = @Index(name = "idx_journal_entries_tenant_date", columnList = "tenant_id, business_date"))
public class JournalEntry extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "entry_no", nullable = false, length = 30)
    private String entryNo;
    /** Accounting date; decides the fiscal period. */
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    @Column(name = "value_date")
    private LocalDate valueDate;
    @Column(nullable = false, length = 500)
    private String description;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private JournalSource source;
    /** e.g. LOAN_DISBURSED, SAVINGS_DEPOSITED, MANUAL. */
    @Column(name = "event_type", nullable = false, length = 60)
    private String eventType;
    @Column(name = "source_event_id", length = 120)
    private String sourceEventId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private JournalStatus status;
    @Column(nullable = false, length = 3)
    private String currency;
    /** ALL unless the entry belongs to one book only (IFRS 9 allowance, regulatory provision). */
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Book book;
    /** Upload id of the supporting document of a manual journal. */
    @Column(name = "supporting_document_id")
    private UUID supportingDocumentId;
    @Column(name = "reversal_of_id")
    private UUID reversalOfId;
    @Column(name = "reversed_by_id")
    private UUID reversedById;
    @Column(length = 500)
    private String reason;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "posted_at")
    private LocalDateTime postedAt;
    @Column(name = "review_comment", length = 500)
    private String reviewComment;
}
