package tz.com.microfinace.selfService.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A complaint, dispute or service request (BP-42, BP-43), from any channel or referred by the regulator or ombudsman:
 * severity sets the SLA; it is assigned, investigated, resolved with any refund or waiver approved by a second person,
 * confirmed or escalated by the customer, and closed with a root cause.
 */
@Getter
@Setter
@Entity
@Table(name = "customer_complaints", uniqueConstraints = @UniqueConstraint(name = "uq_complaint_no", columnNames = {"tenant_id", "complaint_no"}))
public class Complaint extends BaseEntity<UUID> {
    /** RESOLVED is closed (with a root cause from the service desk). */
    public enum Status { OPEN, ASSIGNED, PROPOSED, ESCALATED, RESOLVED }

    public enum Severity { LOW, MEDIUM, HIGH, CRITICAL }

    public enum Source { CUSTOMER, REGULATOR, OMBUDSMAN }

    /** Why it happened (closure code for root-cause analytics). */
    public enum RootCause { STAFF_CONDUCT, PROCESS_ERROR, SYSTEM_ERROR, PRICING_DISCLOSURE, COLLECTIONS_CONDUCT, FRAUD, THIRD_PARTY, PRODUCT_DESIGN, CUSTOMER_MISUNDERSTANDING, NO_FAULT }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "complaint_no", nullable = false, length = 30)
    private String complaintNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(nullable = false, length = 10)
    private String channel;
    @Column(nullable = false, length = 40)
    private String category;
    @Column(nullable = false, length = 2000)
    private String text;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.OPEN;
    @Column(name = "due_at", nullable = false)
    private LocalDateTime dueAt;
    @Column(length = 2000)
    private String response;
    @Column(name = "resolved_by")
    private UUID resolvedBy;
    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Severity severity;
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Source source;
    /** The regulator's or ombudsman's own reference and deadline. */
    @Column(name = "external_reference", length = 100)
    private String externalReference;
    @Column(name = "external_deadline")
    private java.time.LocalDate externalDeadline;
    @Column(length = 60)
    private String team;
    @Column(name = "assigned_to")
    private UUID assignedTo;
    /** The account, loan, card or remittance it is about. */
    @Column(name = "linked_type", length = 20)
    private String linkedType;
    @Column(name = "linked_id")
    private UUID linkedId;
    /** A disputed instalment: its penalties stop while the dispute is open. */
    @Column(name = "disputed_instalment_id")
    private UUID disputedInstalmentId;
    @Column(name = "disputed_amount", precision = 19, scale = 2)
    private java.math.BigDecimal disputedAmount;
    @Column(name = "proposed_resolution", length = 2000)
    private String proposedResolution;
    @Column(name = "proposed_at")
    private LocalDateTime proposedAt;
    @Column(name = "customer_confirmed")
    private Boolean customerConfirmed;
    @Column(name = "escalated_at")
    private LocalDateTime escalatedAt;
    @Column(name = "escalation_reason", length = 1000)
    private String escalationReason;
    @Enumerated(EnumType.STRING)
    @Column(name = "root_cause", length = 30)
    private RootCause rootCause;
    @Column(name = "within_sla")
    private Boolean withinSla;
}
