package tz.com.microfinace.openBanking.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A third party building on the open APIs (BP-60 partner onboarding): application, due diligence and contract,
 * sandbox, conformance, production. Platform-level: one partner may serve customers of many institutions.
 */
@Getter
@Setter
@Entity
@Table(name = "api_partners")
public class ApiPartner extends BaseEntity<UUID> {
    public enum Status { APPLIED, SANDBOX, PRODUCTION, SUSPENDED, REJECTED }

    @Column(nullable = false, length = 150)
    private String name;
    @Column(name = "contact_email", nullable = false, length = 150)
    private String contactEmail;
    @Column(length = 200)
    private String website;
    @Column(length = 2)
    private String country;
    @Column(length = 1000)
    private String purpose;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private Status status = Status.APPLIED;
    @Column(name = "due_diligence", length = 2000)
    private String dueDiligence;
    @Column(name = "contract_ref", length = 100)
    private String contractRef;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "production_by")
    private UUID productionBy;
    @Column(name = "status_reason", length = 500)
    private String statusReason;
}
