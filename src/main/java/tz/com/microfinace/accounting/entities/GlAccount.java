package tz.com.microfinace.accounting.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** An account of an institution's chart of accounts. Header accounts group others; only posting accounts take journal lines. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "gl_accounts", uniqueConstraints = @UniqueConstraint(name = "uq_gl_accounts_tenant_code", columnNames = {"tenant_id", "code"}),
        indexes = @Index(name = "idx_gl_accounts_tenant_parent", columnList = "tenant_id, parent_id"))
public class GlAccount extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 40)
    private String code;
    @Column(nullable = false, length = 150)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountType type;
    @Column(name = "parent_id")
    private UUID parentId;
    /** Header accounts only group; postings go to the other (posting) accounts. */
    @Column(nullable = false)
    private boolean header;
    /** Empty = the institution's base currency. */
    @Column(length = 3)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountStatus status;
    @Enumerated(EnumType.STRING)
    @Column(name = "system_account")
    private SystemAccount systemAccount;
    @Column(length = 500)
    private String description;

    public boolean isActive() {
        return status == AccountStatus.ACTIVE;
    }

    public boolean isPostable() {
        return !header && isActive();
    }
}
