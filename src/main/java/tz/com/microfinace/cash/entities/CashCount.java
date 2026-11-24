package tz.com.microfinace.cash.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A count of a till or vault by denomination: the closing count of a session, or a surprise count (BP-33 step 8). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "cash_counts")
public class CashCount extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "till_session_id")
    private UUID tillSessionId;
    @Column(name = "vault_id")
    private UUID vaultId;
    @Column(nullable = false)
    private boolean surprise;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal expected;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal counted;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal variance;
    @Column(length = 500)
    private String comment;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "cash_count_lines", joinColumns = @JoinColumn(name = "count_id"))
    @OrderColumn(name = "position")
    private List<CountLine> lines = new ArrayList<>();
    /** A surprise count that did not agree is investigated (BP-33 step 8): OPEN until someone else records the finding. */
    @Column(name = "investigation", length = 10)
    private String investigation;
    @Column(name = "finding", length = 1000)
    private String finding;
    @Column(name = "resolved_by")
    private UUID resolvedBy;
    @Column(name = "resolved_at")
    private java.time.LocalDateTime resolvedAt;
}
