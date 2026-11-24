package tz.com.microfinace.bnpl.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.loans.entities.Channel;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A merchant selling on BNPL through the institution (BP-69 step 1): know-your-business, the settlement account it is
 * paid into, the merchant discount rate it pays on each sale, the BNPL product its customers get, and the partner
 * client its checkout system signs in with. Proposed by one person and approved by another.
 */
@Entity
@Table(name = "bnpl_merchants", uniqueConstraints = @UniqueConstraint(name = "uk_bnpl_merchant_no", columnNames = {"tenant_id", "merchant_no"}))
@Getter
@Setter
@NoArgsConstructor
public class BnplMerchant extends BaseEntity<UUID> {
    public enum Status { PROPOSED, ACTIVE, SUSPENDED, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "merchant_no", nullable = false, length = 30)
    private String merchantNo;
    @Column(nullable = false, length = 200)
    private String name;
    @Column(name = "registration_no", nullable = false, length = 60)
    private String registrationNo;
    @Column(length = 30)
    private String tin;
    @Column(name = "owner_name", nullable = false, length = 200)
    private String ownerName;
    @Column(length = 30)
    private String phone;
    @Column(length = 300)
    private String address;
    /** Certificate of incorporation, business licence and the owners' IDs. */
    @Column(name = "kyb_file_id", nullable = false)
    private UUID kybFileId;
    /** The partner client of the merchant's checkout or point-of-sale system (open banking registration). */
    @Column(name = "client_id", nullable = false, length = 60)
    private String clientId;
    @Column(name = "product_id", nullable = false)
    private UUID productId;
    /** Merchant discount rate: what the merchant pays the institution on each sale, in percent. */
    @Column(name = "discount_rate", nullable = false, precision = 9, scale = 4)
    private BigDecimal discountRate;
    @Column(name = "max_basket", nullable = false, precision = 19, scale = 2)
    private BigDecimal maxBasket;
    @Enumerated(EnumType.STRING)
    @Column(name = "settlement_channel", nullable = false, length = 20)
    private Channel settlementChannel;
    @Column(name = "settlement_account", nullable = false, length = 60)
    private String settlementAccount;
    @Column(name = "settlement_account_name", nullable = false, length = 200)
    private String settlementAccountName;
    /** The branch that looks after the merchant: its plans, refunds and settlements are booked there. */
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
    @Column(name = "status_reason", length = 500)
    private String statusReason;
    @Column(name = "proposed_by", nullable = false)
    private UUID proposedBy;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
}
