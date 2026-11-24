package tz.com.microfinace.remittances.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A remittance partner's statement for a period and currency (E-44), reconciled against our remittances, settlements and
 * our position with the partner. Amounts are from our side: positive when the partner owes us more (an inbound
 * remittance, a payment we made to it), negative when we owe it more.
 */
@Entity
@Table(name = "remittance_partner_statements", indexes = @Index(name = "ix_partner_statements_partner", columnList = "tenant_id, partner_id"))
@Getter
@Setter
@NoArgsConstructor
public class PartnerStatement extends BaseEntity<UUID> {
    public enum Status { BREAKS, RECONCILED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "partner_id", nullable = false)
    private UUID partnerId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "period_from", nullable = false)
    private LocalDate periodFrom;
    @Column(name = "period_to", nullable = false)
    private LocalDate periodTo;
    /** What the partner says it owes us at the end of the period (negative: what we owe it). */
    @Column(name = "closing_balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal closingBalance;
    /** Our position with the partner at the end of the period, from our records. */
    @Column(name = "our_balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal ourBalance;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status;
    @Column(name = "imported_by", nullable = false)
    private UUID importedBy;
    @Column(name = "reconciled_at")
    private LocalDateTime reconciledAt;
    @ElementCollection
    @CollectionTable(name = "remittance_statement_lines", joinColumns = @JoinColumn(name = "statement_id"))
    @OrderColumn(name = "position")
    private List<Line> lines = new ArrayList<>();

    /** A statement line, or one of our items the statement lacks (source OURS), and how it matched. */
    @Embeddable
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Line {
        public enum Source { STATEMENT, OURS }

        public enum Match { MATCHED, AMOUNT_MISMATCH, UNKNOWN, MISSING_FROM_STATEMENT, RESOLVED }

        @Enumerated(EnumType.STRING)
        @Column(nullable = false, length = 10)
        private Source source;
        @Column(name = "value_date")
        private LocalDate valueDate;
        @Column(nullable = false, length = 100)
        private String reference;
        /** Statement amount (STATEMENT) or our amount (OURS), from our side. */
        @Column(nullable = false, precision = 19, scale = 2)
        private BigDecimal amount;
        @Column(name = "our_amount", precision = 19, scale = 2)
        private BigDecimal ourAmount;
        /** REMITTANCE or SETTLEMENT, and our record's number. */
        @Column(name = "matched_kind", length = 12)
        private String matchedKind;
        @Column(name = "matched_no", length = 40)
        private String matchedNo;
        @Enumerated(EnumType.STRING)
        @Column(nullable = false, length = 25)
        private Match match;
        @Column(length = 300)
        private String note;
        @Column(name = "resolved_by")
        private UUID resolvedBy;
    }
}
