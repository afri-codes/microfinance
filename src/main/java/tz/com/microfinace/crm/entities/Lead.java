package tz.com.microfinace.crm.entities;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.keySecrets.services.Sealing;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A prospect (BP-06): from a campaign, a referral, a walk-in, USSD or the web, or field prospecting. Its phone is kept
 * encrypted with a blind index (for the duplicate check); assigned to an officer, qualified or disqualified with a
 * reason, and converted into a customer, keeping the referrer for referral rewards.
 */
@Entity
@Table(name = "crm_leads", uniqueConstraints = @UniqueConstraint(name = "uk_lead_no", columnNames = {"tenant_id", "lead_no"}),
        indexes = {@Index(name = "ix_leads_phone", columnList = "tenant_id, phone_index"), @Index(name = "ix_leads_officer", columnList = "tenant_id, assigned_to, status")})
@Getter
@Setter
@NoArgsConstructor
public class Lead extends BaseEntity<UUID> {
    public enum Status { NEW, CONTACTED, QUALIFIED, DISQUALIFIED, CONVERTED }

    public enum Source { CAMPAIGN, REFERRAL, WALK_IN, USSD, WEB, FIELD }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "lead_no", nullable = false, length = 30)
    private String leadNo;
    @Column(name = "full_name", nullable = false, length = 200)
    private String fullName;
    @Column(name = "phone_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String phoneEnc;
    @Column(name = "phone_plain", length = 30)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String phonePlain;
    @JsonIgnore
    @Column(name = "phone_index", length = 100)
    private String phoneIndex;
    @Column(name = "id_number_index", length = 100)
    @JsonIgnore
    private String idNumberIndex;
    @Column(length = 200)
    private String location;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(name = "product_interest", length = 100)
    private String productInterest;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Source source;
    @Column(length = 100)
    private String campaign;
    /** The customer who referred them (referral rewards). */
    @Column(name = "referrer_customer_id")
    private UUID referrerCustomerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.NEW;
    @Column(name = "assigned_to")
    private UUID assignedTo;
    @Column(name = "estimated_monthly_income", precision = 19, scale = 2)
    private java.math.BigDecimal estimatedMonthlyIncome;
    @Column(name = "qualification_note", length = 1000)
    private String qualificationNote;
    @Column(name = "disqualify_reason", length = 300)
    private String disqualifyReason;
    @Column(name = "customer_id")
    private UUID customerId;
    @Column(name = "converted_at")
    private LocalDateTime convertedAt;
    @Column(name = "acknowledged", nullable = false)
    private boolean acknowledged;

    public String getPhone() {
        return phoneEnc != null ? Sealing.open("crm.lead.phone", phoneEnc) : phonePlain;
    }

    public void setPhone(String normalised) {
        phoneEnc = Sealing.seal(tenantId, "crm.lead.phone", normalised);
        phonePlain = phoneEnc == null ? normalised : null;
    }
}
