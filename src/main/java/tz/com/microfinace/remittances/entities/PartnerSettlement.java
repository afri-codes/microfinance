package tz.com.microfinace.remittances.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Money moved between the institution and a remittance partner to settle their position (E-44): RECEIVED from the
 * partner for inbound remittances paid out here (Dr bank, Cr partner settlement), or PAID to it to fund outbound ones
 * (Dr partner settlement, Cr bank). Recorded by one person, posted on another's approval.
 */
@Entity
@Table(name = "remittance_partner_settlements", indexes = @Index(name = "ix_partner_settlements_partner", columnList = "tenant_id, partner_id"))
@Getter
@Setter
@NoArgsConstructor
public class PartnerSettlement extends BaseEntity<UUID> {
    public enum Direction { RECEIVED, PAID }

    public enum Status { PREPARED, POSTED, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "partner_id", nullable = false)
    private UUID partnerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Direction direction;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "value_date", nullable = false)
    private LocalDate valueDate;
    @Column(name = "bank_reference", nullable = false, length = 100)
    private String bankReference;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.PREPARED;
    @Column(name = "prepared_by", nullable = false)
    private UUID preparedBy;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
}
