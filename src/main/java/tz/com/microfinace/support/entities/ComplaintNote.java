package tz.com.microfinace.support.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** An investigation note on a complaint (BP-43 step 3), with any evidence files. */
@Entity
@Table(name = "complaint_notes", indexes = @Index(name = "ix_complaint_notes", columnList = "complaint_id, created_at"))
@Getter
@Setter
@NoArgsConstructor
public class ComplaintNote extends BaseEntity<UUID> {
    @Column(name = "complaint_id", nullable = false)
    private UUID complaintId;
    @Column(nullable = false, length = 2000)
    private String note;
    @Column(name = "file_ids", length = 1000)
    private String fileIds;
}
