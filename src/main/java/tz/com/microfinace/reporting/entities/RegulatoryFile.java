package tz.com.microfinace.reporting.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** The exact file submitted for a return (BP-40): byte for byte, with its SHA-256; never changed. */
@Entity
@Table(name = "reg_files", indexes = @Index(name = "ix_reg_files_return", columnList = "return_id"))
@Getter
@Setter
@NoArgsConstructor
public class RegulatoryFile extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "return_id", nullable = false)
    private UUID returnId;
    @Column(name = "file_name", nullable = false, length = 200)
    private String fileName;
    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;
    @Column(nullable = false, columnDefinition = "bytea")
    private byte[] content;
    @Column(nullable = false, length = 64)
    private String sha256;
}
