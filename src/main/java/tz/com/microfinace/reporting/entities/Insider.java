package tz.com.microfinace.reporting.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.util.UUID;

/** A customer who is an insider of the institution (director, staff, related party): their loans are reported (BP-40). */
@Entity
@Table(name = "reg_insiders", indexes = @Index(name = "ix_reg_insiders", columnList = "tenant_id, customer_id"))
@Getter
@Setter
@NoArgsConstructor
public class Insider extends BaseEntity<UUID> {
    public enum Relationship { DIRECTOR, SENIOR_MANAGER, STAFF, SHAREHOLDER, RELATED_PARTY }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Relationship relationship;
    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;
    @Column(name = "to_date")
    private LocalDate toDate;
    @Column(length = 300)
    private String note;
}
