package tz.com.microfinace.fieldApp.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** Something the supervisor looks at (BP-31 controls): cash over the limit, collections at one point or far from the client, a missed visit. */
@Getter
@Setter
@Entity
@Table(name = "field_alerts", indexes = @Index(name = "ix_field_alerts_open", columnList = "tenant_id, status"))
public class FieldAlert extends BaseEntity<UUID> {
    public enum Kind { CASH_OVER_LIMIT, GPS_CLUSTER, FAR_FROM_CLIENT, MISSED_VISIT }

    public enum Status { OPEN, CLOSED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "officer_id", nullable = false)
    private UUID officerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;
    @Column(name = "alert_date", nullable = false)
    private LocalDate alertDate;
    @Column(name = "dedupe_key", nullable = false, length = 200)
    private String dedupeKey;
    @Column(nullable = false, length = 1000)
    private String detail;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.OPEN;
    @Column(name = "closed_by")
    private UUID closedBy;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
    @Column(name = "closing_note", length = 500)
    private String closingNote;
}
