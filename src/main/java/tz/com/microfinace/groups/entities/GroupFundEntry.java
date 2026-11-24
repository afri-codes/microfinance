package tz.com.microfinace.groups.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** A movement of a group's money held by the institution (group savings fund, social fund) in account 2470. */
@Getter
@Setter
@Entity
@Table(name = "group_fund_entries", indexes = @Index(name = "ix_group_fund_group", columnList = "group_id, fund"))
public class GroupFundEntry extends BaseEntity<UUID> {
    public enum Fund { GROUP_SAVINGS, SOCIAL }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "group_id", nullable = false)
    private UUID groupId;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(length = 3, nullable = false)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Fund fund;
    /** Positive in, negative out. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(name = "customer_id")
    private UUID customerId;
    @Column(name = "meeting_id")
    private UUID meetingId;
    @Column(nullable = false, length = 300)
    private String narration;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
}
