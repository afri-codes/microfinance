package tz.com.microfinace.fraud.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** The institution's fraud thresholds (BP-39); tuned after cases ("root cause and rule tuning"). */
@Entity
@Table(name = "fraud_settings", uniqueConstraints = @UniqueConstraint(name = "uq_fraud_settings_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class FraudSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** A phone shared by this many customers raises an alert ... */
    @Column(name = "shared_phone_alert", nullable = false)
    private int sharedPhoneAlert = 3;
    /** ... and blocks a new customer with it. */
    @Column(name = "shared_phone_block", nullable = false)
    private int sharedPhoneBlock = 5;
    /** A field visit with GPS is expected this many days before a payout (when the institution uses the field app). */
    @Column(name = "visit_window_days", nullable = false)
    private int visitWindowDays = 90;
    /** Insider signals at the payout add up to this score: an alert ... */
    @Column(name = "alert_score", nullable = false)
    private int alertScore = 30;
    /** ... and at this, the payout is frozen and a case opened. */
    @Column(name = "freeze_score", nullable = false)
    private int freezeScore = 60;
    /** Field collections not handed over after this many days. */
    @Column(name = "handover_days", nullable = false)
    private int handoverDays = 2;
    /** Far-from-client collections by one officer in 30 days. */
    @Column(name = "far_collections", nullable = false)
    private int farCollections = 3;
    /** Exports or personal-data views by one user in an hour. */
    @Column(name = "export_threshold", nullable = false)
    private int exportThreshold = 20;
    /** Working hours (local), outside which configuration changes alert. */
    @Column(name = "work_start_hour", nullable = false)
    private int workStartHour = 7;
    @Column(name = "work_end_hour", nullable = false)
    private int workEndHour = 19;
    /** Smallest linked group of customers the graph reports. */
    @Column(name = "ring_min_size", nullable = false)
    private int ringMinSize = 3;
    /** A linked group scoring this raises an alert. */
    @Column(name = "ring_alert_score", nullable = false)
    private int ringAlertScore = 50;
}
