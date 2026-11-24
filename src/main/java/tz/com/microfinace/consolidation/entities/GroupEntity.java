package tz.com.microfinace.consolidation.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A legal entity of a group: invited by the parent, active once the entity's own staff accept (their ledger is then read
 * for the group close). Equity is translated at the rate when it joined (historical), unless the group accountant set it.
 */
@Entity
@Table(name = "cons_group_entities", uniqueConstraints = @UniqueConstraint(name = "uq_cons_group_entities", columnNames = {"group_id", "tenant_id"}))
@Getter
@Setter
@NoArgsConstructor
public class GroupEntity extends BaseEntity<UUID> {
    public enum Status { INVITED, ACTIVE, DECLINED, LEFT }

    @Column(name = "group_id", nullable = false)
    private UUID groupId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "tenant_code", nullable = false, length = 50)
    private String tenantCode;
    @Column(name = "legal_name", nullable = false, length = 200)
    private String legalName;
    @Column(name = "country_code", length = 2)
    private String countryCode;
    @Column(name = "regulator", length = 100)
    private String regulator;
    @Column(name = "base_currency", nullable = false, length = 3)
    private String baseCurrency;
    @Column(name = "ownership_percent", nullable = false, precision = 7, scale = 4)
    private BigDecimal ownershipPercent;
    @Column(nullable = false)
    private boolean parent;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.INVITED;
    @Column(name = "accepted_by")
    private UUID acceptedBy;
    @Column(name = "accepted_at")
    private LocalDateTime acceptedAt;
    /** 1 base = rate group currency, for equity. */
    @Column(name = "equity_rate", precision = 24, scale = 10)
    private BigDecimal equityRate;
}
