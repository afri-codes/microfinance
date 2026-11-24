package tz.com.microfinace.groups.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A member of a group, an official for a term, and whether they signed the social guarantee (BP-10 steps 2, 3, 7). */
@Getter
@Setter
@Entity
@Table(name = "group_members", indexes = {@Index(name = "ix_group_members_group", columnList = "group_id"),
        @Index(name = "ix_group_members_customer", columnList = "tenant_id, customer_id")})
public class GroupMember extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "group_id", nullable = false)
    private UUID groupId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "customer_no", length = 30)
    private String customerNo;
    @Column(name = "display_name", length = 200)
    private String displayName;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MemberRole role = MemberRole.MEMBER;
    @Column(name = "term_ends_on")
    private LocalDate termEndsOn;
    @Column(name = "joined_on", nullable = false)
    private LocalDate joinedOn;
    @Column(name = "left_on")
    private LocalDate leftOn;
    @Column(name = "left_reason", length = 300)
    private String leftReason;
    @Column(name = "guarantee_signed_at")
    private LocalDateTime guaranteeSignedAt;

    public boolean isActive() {
        return leftOn == null;
    }
}
