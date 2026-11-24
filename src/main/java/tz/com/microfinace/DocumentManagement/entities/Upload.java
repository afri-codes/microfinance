package tz.com.microfinace.DocumentManagement.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigInteger;
import java.util.UUID;

/**
 * A stored file, owned by one tenant (tenantId null = the platform operator). Only users of the same tenant can find
 * or download it. id, createdBy, createdAt and updatedAt come from BaseEntity.
 */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "uploads", indexes = @Index(name = "idx_uploads_tenant", columnList = "tenant_id"))
public class Upload extends BaseEntity<UUID> {

    @Column(name = "tenant_id")
    private UUID tenantId;
    /** Generated name on disk; never the client's original file name. */
    @Column(name = "file_name", nullable = false, unique = true)
    private String fileName;
    @Column(name = "file_type", nullable = false)
    @Enumerated(EnumType.STRING)
    private DocumentType fileType;
    @Column(name = "file_desc")
    private String fileDescription;
    /** Detected from the file content, not from the name or the client. */
    @Column(name = "content_type")
    private String contentType;
    @Column(name = "file_size_kb")
    private BigInteger kbSize;
}
