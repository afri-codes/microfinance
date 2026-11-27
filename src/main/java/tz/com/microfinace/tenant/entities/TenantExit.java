package tz.com.microfinace.tenant.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A terminated institution's way out (BP-02 step 8): the full export delivered to it, the date its data may be purged
 * after the retention period, and the purge certificate.
 */
@Entity
@Table(name = "tenant_exits", uniqueConstraints = @UniqueConstraint(name = "uk_tenant_exit", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class TenantExit extends BaseEntity<UUID> {
    public enum Status { EXPORTED, EXPORT_FAILED, PURGED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "tenant_code", nullable = false, length = 50)
    private String tenantCode;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(name = "export_file", length = 500)
    private String exportFile;
    @Column(name = "export_sha256", length = 64)
    private String exportSha256;
    @Column(name = "exported_rows")
    private Long exportedRows;
    @Column(name = "export_error", length = 1000)
    private String exportError;
    @Column(name = "purge_after", nullable = false)
    private LocalDate purgeAfter;
    @Column(name = "purged_at")
    private LocalDateTime purgedAt;
    @Column(name = "purged_rows")
    private Long purgedRows;
    /** What was deleted, per table, and what was kept and why (JSON); its hash is the certificate number. */
    @Column(name = "purge_certificate", columnDefinition = "text")
    private String purgeCertificate;
    @Column(name = "certificate_sha256", length = 64)
    private String certificateSha256;
}
