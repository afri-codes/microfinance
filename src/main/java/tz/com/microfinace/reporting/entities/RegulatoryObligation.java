package tz.com.microfinace.reporting.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.reporting.services.RegulatoryTemplates;

import java.util.UUID;

/** A return the institution owes its regulator (BP-40 regulatory calendar): template, frequency, due days after the period, owner. */
@Entity
@Table(name = "reg_obligations", uniqueConstraints = @UniqueConstraint(name = "uq_reg_obligations", columnNames = {"tenant_id", "template_code"}))
@Getter
@Setter
@NoArgsConstructor
public class RegulatoryObligation extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "template_code", nullable = false, length = 50)
    private String templateCode;
    @Column(nullable = false, length = 200)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RegulatoryTemplates.Frequency frequency;
    @Column(name = "due_days", nullable = false)
    private int dueDays;
    @Column(name = "owner_id")
    private UUID ownerId;
    /** Reminders start this many days before the due date. */
    @Column(name = "remind_days", nullable = false)
    private int remindDays = 5;
    @Column(nullable = false)
    private boolean active = true;
}
