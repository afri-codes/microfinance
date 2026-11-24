package tz.com.microfinace.cards.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A customer's dispute of a cleared card payment (chargeback, E-44): opened by staff within the scheme's window, sent to
 * the processor, optionally with a provisional credit to the customer approved by a second person, and decided WON
 * (the processor's next settlement is reduced) or LOST (any provisional credit is taken back).
 */
@Entity
@Table(name = "card_disputes", uniqueConstraints = @UniqueConstraint(name = "uk_card_dispute_no", columnNames = {"tenant_id", "dispute_no"}),
        indexes = @Index(name = "ix_card_disputes_status", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class CardDispute extends BaseEntity<UUID> {
    public enum Reason { NOT_RECEIVED, NOT_AS_DESCRIBED, DUPLICATE, NOT_AUTHORISED, CANCELLED, WRONG_AMOUNT }

    public enum Status { OPEN, WON, LOST, WITHDRAWN }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "dispute_no", nullable = false, length = 30)
    private String disputeNo;
    @Column(name = "authorisation_id", nullable = false)
    private UUID authorisationId;
    @Column(name = "card_id", nullable = false)
    private UUID cardId;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Reason reason;
    @Column(nullable = false, length = 1000)
    private String description;
    @Column(name = "evidence_file_id")
    private UUID evidenceFileId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status = Status.OPEN;
    @Column(name = "opened_by", nullable = false)
    private UUID openedBy;
    /** The processor's case reference, once it took the dispute. */
    @Column(name = "processor_case_ref", length = 100)
    private String processorCaseRef;
    @Column(name = "provisional_credit_tx")
    private UUID provisionalCreditTx;
    @Column(name = "provisional_credit_by")
    private UUID provisionalCreditBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(length = 500)
    private String outcomeNote;
    /** WON: what the processor gives back; nets its next settlement. */
    @Column(name = "settlement_id")
    private UUID settlementId;
    /** LOST with a provisional credit the account could not repay: absorbed as a loss. */
    @Column(name = "written_off", precision = 19, scale = 2)
    private BigDecimal writtenOff;
}
