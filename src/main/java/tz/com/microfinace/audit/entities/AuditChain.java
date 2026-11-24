package tz.com.microfinace.audit.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Head of one tenant's hash chain: the last sealed record's position and hash. "PLATFORM" keys the platform chain. */
@Entity
@Table(name = "audit_chains")
@Getter
@Setter
@NoArgsConstructor
public class AuditChain {
    public static final String GENESIS = "0".repeat(64);

    @Id
    @Column(name = "chain_key", length = 40)
    private String chainKey;
    @Column(name = "last_index", nullable = false)
    private long lastIndex;
    @Column(name = "last_hash", nullable = false, length = 64)
    private String lastHash = GENESIS;

    public AuditChain(String chainKey) {
        this.chainKey = chainKey;
    }
}
