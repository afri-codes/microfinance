package tz.com.microfinace.tenant.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** White-label settings (FR-TEN-05). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "tenant_branding")
public class TenantBranding extends BaseEntity<UUID> {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false, unique = true)
    private Tenant tenant;
    /** Upload id of the logo (DocumentManagement). */
    @Column(name = "logo_file_id")
    private UUID logoFileId;
    @Column(name = "primary_color", length = 7)
    private String primaryColor;
    @Column(name = "secondary_color", length = 7)
    private String secondaryColor;
    @Column(name = "sms_sender_id", length = 11)
    private String smsSenderId;
    @Column(name = "email_from")
    private String emailFrom;
    @Column(name = "custom_domain", unique = true)
    private String customDomain;
    /** Proof of control of the custom domain (BP-01 step 7): a TXT record _microfinance-verify.&lt;domain&gt; with this value. */
    @Column(name = "domain_verification_token", length = 64)
    private String domainVerificationToken;
    /** Set once the TXT record was found; the ingress then gets a certificate for the domain. Cleared when the domain changes. */
    @Column(name = "domain_verified_at")
    private java.time.LocalDateTime domainVerifiedAt;
}
