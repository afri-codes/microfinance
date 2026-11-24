package tz.com.microfinace.socialPerformance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A quarter's social performance and client protection report (BP-66), reviewed by the board with portfolio quality. */
@Entity
@Table(name = "sp_reports", uniqueConstraints = @UniqueConstraint(name = "uq_sp_reports", columnNames = {"tenant_id", "period", "version"}))
@Getter
@Setter
@NoArgsConstructor
public class SocialReport extends BaseEntity<UUID> {
    public enum Status { DRAFT, BOARD_REVIEWED, SUPERSEDED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** 2026-Q4. */
    @Column(nullable = false, length = 10)
    private String period;
    @Column(nullable = false)
    private int version;
    @Column(nullable = false, columnDefinition = "text")
    private String data;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;
    @Column(name = "prepared_by", nullable = false)
    private UUID preparedBy;
    @Column(name = "board_minute", length = 200)
    private String boardMinute;
    @Column(name = "board_comment", length = 1000)
    private String boardComment;
    @Column(name = "reviewed_by")
    private UUID reviewedBy;
    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;
}
