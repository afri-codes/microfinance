package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.util.UUID;

/**
 * An ICT supplier in the register (BP-76): what it provides, which data it reaches and where, how critical it is, who
 * it serves, its review and its exit plan. PROPOSED, then APPROVED after due diligence, ACTIVE once a contract with the
 * mandatory clauses is on file, EXITING and TERMINATED at the end.
 */
@Entity
@Table(name = "ops_suppliers", uniqueConstraints = @UniqueConstraint(name = "uq_ops_suppliers_name", columnNames = "name"))
@Getter
@Setter
@NoArgsConstructor
public class Supplier extends BaseEntity<UUID> {
    public enum Category { CLOUD, PAYMENT_PROVIDER, PAYMENT_SCHEME, SMS_GATEWAY, CREDIT_BUREAU, KYC_VENDOR, TAX_AUTHORITY_GATEWAY, SOFTWARE, OTHER }

    public enum Criticality { CRITICAL, IMPORTANT, STANDARD }

    public enum Status { PROPOSED, APPROVED, ACTIVE, EXITING, TERMINATED, REJECTED }

    @Column(nullable = false, length = 150)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Category category;
    @Column(nullable = false, length = 1000)
    private String services;
    /** Personal and financial data it can reach, e.g. "customer names, phones, loan balances". */
    @Column(name = "data_accessed", nullable = false, length = 500)
    private String dataAccessed;
    /** Countries or regions where it processes and stores the data. */
    @Column(name = "data_location", nullable = false, length = 200)
    private String dataLocation;
    @Column(name = "sub_processors", length = 1000)
    private String subProcessors;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Criticality criticality;
    /** The integration it is behind (credit-bureau, payment-rail, tax-authority, payment-service, sms-gateway), if any. */
    @Column(name = "integration_key", length = 40)
    private String integrationKey;
    /** "ALL" or the institutions it serves (comma-separated ids). */
    @Column(name = "tenant_scope", nullable = false, length = 2000)
    private String tenantScope = "ALL";
    @Column(name = "contact", length = 300)
    private String contact;
    @Column(name = "exit_plan", length = 2000)
    private String exitPlan;
    @Column(name = "secondary_supplier_id")
    private UUID secondarySupplierId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
    @Column(name = "last_review_on")
    private LocalDate lastReviewOn;
    @Column(name = "next_review_on")
    private LocalDate nextReviewOn;
    @Column(name = "exit_tested_on")
    private LocalDate exitTestedOn;
}
