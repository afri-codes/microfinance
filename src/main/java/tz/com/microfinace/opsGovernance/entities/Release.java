package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A software release and its supply-chain evidence (BP-78): what CI ran and found, who reviewed it, the signed image
 * and SBOM. Production needs every gate passed or a recorded waiver; tenants see the notes once published.
 */
@Entity
@Table(name = "ops_releases", uniqueConstraints = @UniqueConstraint(name = "uq_ops_releases_version", columnNames = "version"))
@Getter
@Setter
@NoArgsConstructor
public class Release extends BaseEntity<UUID> {
    public enum Status { REGISTERED, APPROVED, REJECTED, DEPLOYED, ROLLED_BACK }

    @Column(nullable = false, length = 40)
    private String version;
    @Column(name = "commit_sha", nullable = false, length = 64)
    private String commitSha;
    @Column(name = "image_digest", length = 100)
    private String imageDigest;
    @Column(name = "image_signed", nullable = false)
    private boolean imageSigned;
    @Column(name = "sbom_sha256", length = 64)
    private String sbomSha256;
    @Column(name = "author", nullable = false, length = 120)
    private String author;
    /** Comma-separated reviewer names (peer review by someone other than the author). */
    @Column(nullable = false, length = 300)
    private String reviewers;
    /** Touches money flows or security: needs a senior reviewer. */
    @Column(nullable = false)
    private boolean sensitive;
    @Column(name = "senior_reviewer", length = 120)
    private String seniorReviewer;
    @Column(name = "unit_tests_passed", nullable = false)
    private boolean unitTestsPassed;
    @Column(name = "contract_tests_passed", nullable = false)
    private boolean contractTestsPassed;
    @Column(name = "secret_scan_clean", nullable = false)
    private boolean secretScanClean;
    @Column(name = "sast_critical", nullable = false)
    private int sastCritical;
    @Column(name = "dependency_critical", nullable = false)
    private int dependencyCritical;
    @Column(name = "container_critical", nullable = false)
    private int containerCritical;
    @Column(name = "staging_regression_passed", nullable = false)
    private boolean stagingRegressionPassed;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.REGISTERED;
    /** Why a failed gate is accepted, and who accepted it. */
    @Column(length = 1000)
    private String waiver;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "deployed_at")
    private LocalDateTime deployedAt;
    @Column(name = "release_notes", length = 8000)
    private String releaseNotes;
    /** API deprecations announced with the release (BP-78 step 6). */
    @Column(length = 2000)
    private String deprecations;
    @Column(name = "notes_published", nullable = false)
    private boolean notesPublished;
}
