package tz.com.microfinace.socialPerformance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.util.UUID;

/** A client's answers after a loan cycle (BP-66 outcome data): business growth, household assets, satisfaction. */
@Entity
@Table(name = "sp_surveys", indexes = @Index(name = "ix_sp_surveys", columnList = "tenant_id, answered_on"))
@Getter
@Setter
@NoArgsConstructor
public class OutcomeSurvey extends BaseEntity<UUID> {
    public enum Growth { DECLINED, SAME, GREW }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "loan_id")
    private UUID loanId;
    @Column(name = "loan_cycle")
    private Integer loanCycle;
    /** APP, USSD, SMS, FIELD, BRANCH. */
    @Column(nullable = false, length = 20)
    private String channel;
    @Enumerated(EnumType.STRING)
    @Column(name = "business_growth", nullable = false, length = 20)
    private Growth businessGrowth;
    @Column(name = "assets_acquired", nullable = false)
    private boolean assetsAcquired;
    @Column(name = "children_in_school")
    private Boolean childrenInSchool;
    /** 1 (very unhappy) to 5 (very happy). */
    @Column(nullable = false)
    private int satisfaction;
    @Column(length = 500)
    private String comments;
    @Column(name = "answered_on", nullable = false)
    private LocalDate answeredOn;
}
