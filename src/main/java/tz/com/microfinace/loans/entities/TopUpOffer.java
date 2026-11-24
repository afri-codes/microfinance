package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A pre-approved top-up offer from a campaign (BP-25 step 2); taken when a top-up of the loan is drafted. */
@Getter
@Setter
@Entity
@Table(name = "top_up_offers", indexes = @Index(name = "ix_top_up_offers_loan", columnList = "tenant_id, loan_id, status"))
public class TopUpOffer extends BaseEntity<UUID> {
    public enum Status { SENT, NOT_SENT, TAKEN, EXPIRED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "campaign", nullable = false, length = 30)
    private String campaign;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "loan_no", length = 30)
    private String loanNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "max_amount", precision = 19, scale = 2, nullable = false)
    private BigDecimal maxAmount;
    @Column(length = 3)
    private String currency;
    @Column(name = "expires_on", nullable = false)
    private LocalDate expiresOn;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    /** Why it was not sent (no marketing consent, no phone). */
    @Column(length = 200)
    private String note;
    @Column(name = "application_id")
    private UUID applicationId;
}
