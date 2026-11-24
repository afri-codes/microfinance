package tz.com.microfinace.opsGovernance.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.opsGovernance.entities.Release;
import tz.com.microfinace.opsGovernance.repositories.ReleaseRepository;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Secure software release (BP-78): CI registers each release with what its pipeline ran and found (MF-DEV-07 4.1);
 * production needs every gate passed, a peer reviewer other than the author, a senior reviewer for money-flow or
 * security changes, a signed image and an SBOM, or a recorded waiver for a failed gate. Release notes and API
 * deprecations are then published to the institutions.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReleaseService {
    private final ReleaseRepository releaseRepository;

    public record ReleaseRequest(String version, String commitSha, String imageDigest, boolean imageSigned, String sbomSha256, String author,
                                 List<String> reviewers, boolean sensitive, String seniorReviewer, boolean unitTestsPassed, boolean contractTestsPassed,
                                 boolean secretScanClean, int sastCritical, int dependencyCritical, int containerCritical, boolean stagingRegressionPassed,
                                 String releaseNotes, String deprecations) {
    }

    public record ReleaseView(Release release, List<String> gateFailures) {
    }

    /** What institutions see. */
    public record Note(String version, LocalDateTime deployedAt, String notes, String deprecations) {
    }

    @Transactional
    public ReleaseView register(ReleaseRequest r, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        if (r == null || blank(r.version()) || blank(r.commitSha()) || blank(r.author())) {
            throw new AfriException("Give the version, commit and author", ResponseEnum.VALIDATION_ERROR);
        }
        if (releaseRepository.findByVersion(r.version().trim()).isPresent()) {
            throw new AfriException("Release " + r.version() + " is already registered; build a new version", ResponseEnum.VALIDATION_ERROR);
        }
        Release x = new Release();
        x.setVersion(r.version().trim());
        x.setCommitSha(r.commitSha().trim());
        x.setImageDigest(blank(r.imageDigest()) ? null : r.imageDigest().trim());
        x.setImageSigned(r.imageSigned());
        x.setSbomSha256(blank(r.sbomSha256()) ? null : r.sbomSha256().trim());
        x.setAuthor(r.author().trim());
        x.setReviewers(String.join(",", Optional.ofNullable(r.reviewers()).orElse(List.of()).stream().map(String::trim).filter(s -> !s.isEmpty()).toList()));
        x.setSensitive(r.sensitive());
        x.setSeniorReviewer(blank(r.seniorReviewer()) ? null : r.seniorReviewer().trim());
        x.setUnitTestsPassed(r.unitTestsPassed());
        x.setContractTestsPassed(r.contractTestsPassed());
        x.setSecretScanClean(r.secretScanClean());
        x.setSastCritical(Math.max(0, r.sastCritical()));
        x.setDependencyCritical(Math.max(0, r.dependencyCritical()));
        x.setContainerCritical(Math.max(0, r.containerCritical()));
        x.setStagingRegressionPassed(r.stagingRegressionPassed());
        x.setReleaseNotes(blank(r.releaseNotes()) ? null : r.releaseNotes().trim());
        x.setDeprecations(blank(r.deprecations()) ? null : r.deprecations().trim());
        x.setCreatedBy(ctx.userId());
        releaseRepository.save(x);
        return view(x);
    }

    /** Production approval; a failed gate needs a waiver (reason), recorded with the approver. */
    @Transactional
    public ReleaseView approve(String version, String waiver, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        Release r = find(version);
        if (r.getStatus() != Release.Status.REGISTERED) throw new AfriException("Release " + version + " is " + r.getStatus(), ResponseEnum.VALIDATION_ERROR);
        List<String> failures = gateFailures(r);
        List<String> unwaivable = failures.stream().filter(f -> f.startsWith("no peer review") || f.startsWith("the image is not signed")
                || f.startsWith("no SBOM") || f.startsWith("secrets found")).toList();
        if (!unwaivable.isEmpty()) {
            throw new AfriException("Cannot go to production: " + String.join("; ", unwaivable), ResponseEnum.VALIDATION_ERROR);
        }
        if (!failures.isEmpty() && blank(waiver)) {
            throw new AfriException("Gates failed: " + String.join("; ", failures) + ". Record a waiver with the reason to release anyway", ResponseEnum.VALIDATION_ERROR);
        }
        r.setWaiver(failures.isEmpty() ? null : waiver.trim() + " (waived: " + String.join("; ", failures) + ")");
        r.setStatus(Release.Status.APPROVED);
        r.setApprovedBy(ctx.userId());
        r.setApprovedAt(LocalDateTime.now());
        releaseRepository.save(r);
        log.info("Release {} approved for production by {}{}", version, ctx.userId(), r.getWaiver() == null ? "" : " with waiver");
        return view(r);
    }

    @Transactional
    public ReleaseView reject(String version, String reason, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        Release r = find(version);
        if (r.getStatus() != Release.Status.REGISTERED) throw new AfriException("Release " + version + " is " + r.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (blank(reason)) throw new AfriException("Say why", ResponseEnum.VALIDATION_ERROR);
        r.setStatus(Release.Status.REJECTED);
        r.setWaiver("rejected: " + reason.trim());
        releaseRepository.save(r);
        return view(r);
    }

    /** The deployment pipeline reports the rollout; only an approved release can be deployed. */
    @Transactional
    public ReleaseView deployed(String version, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        Release r = find(version);
        if (r.getStatus() != Release.Status.APPROVED) throw new AfriException("Only an approved release is deployed; " + version + " is " + r.getStatus(), ResponseEnum.VALIDATION_ERROR);
        r.setStatus(Release.Status.DEPLOYED);
        r.setDeployedAt(LocalDateTime.now());
        releaseRepository.save(r);
        return view(r);
    }

    @Transactional
    public ReleaseView rolledBack(String version, String reason, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        Release r = find(version);
        if (r.getStatus() != Release.Status.DEPLOYED) throw new AfriException("Release " + version + " is not deployed", ResponseEnum.VALIDATION_ERROR);
        r.setStatus(Release.Status.ROLLED_BACK);
        r.setWaiver((r.getWaiver() == null ? "" : r.getWaiver() + "; ") + "rolled back: " + (blank(reason) ? "SLO breach" : reason.trim()));
        releaseRepository.save(r);
        return view(r);
    }

    @Transactional
    public ReleaseView publishNotes(String version, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        Release r = find(version);
        if (r.getStatus() != Release.Status.DEPLOYED) throw new AfriException("Publish the notes of a deployed release", ResponseEnum.VALIDATION_ERROR);
        if (blank(r.getReleaseNotes())) throw new AfriException("The release has no notes", ResponseEnum.VALIDATION_ERROR);
        r.setNotesPublished(true);
        releaseRepository.save(r);
        return view(r);
    }

    @Transactional(readOnly = true)
    public List<ReleaseView> list(AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        return releaseRepository.findTop50ByOrderByCreatedAtDesc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public List<Note> notes() {
        return releaseRepository.findByNotesPublishedTrueOrderByDeployedAtDesc().stream()
                .map(r -> new Note(r.getVersion(), r.getDeployedAt(), r.getReleaseNotes(), r.getDeprecations())).toList();
    }

    static List<String> gateFailures(Release r) {
        List<String> f = new ArrayList<>();
        Set<String> reviewers = new LinkedHashSet<>(Arrays.asList(r.getReviewers().split(",")));
        reviewers.removeIf(x -> x.isBlank() || x.equalsIgnoreCase(r.getAuthor()));
        if (reviewers.isEmpty()) f.add("no peer review by someone other than the author");
        if (r.isSensitive() && (r.getSeniorReviewer() == null || r.getSeniorReviewer().equalsIgnoreCase(r.getAuthor()))) {
            f.add("money-flow or security change without a senior reviewer");
        }
        if (!r.isImageSigned()) f.add("the image is not signed");
        if (r.getSbomSha256() == null) f.add("no SBOM");
        if (!r.isSecretScanClean()) f.add("secrets found by the secret scan");
        if (!r.isUnitTestsPassed()) f.add("unit or integration tests failed");
        if (!r.isContractTestsPassed()) f.add("contract tests failed");
        if (!r.isStagingRegressionPassed()) f.add("staging regression failed");
        f.addAll(criticals(r));
        return f;
    }

    static List<String> criticals(Release r) {
        List<String> f = new ArrayList<>();
        if (r.getSastCritical() > 0) f.add(r.getSastCritical() + " critical static-analysis finding(s)");
        if (r.getDependencyCritical() > 0) f.add(r.getDependencyCritical() + " critical dependency vulnerability(ies)");
        if (r.getContainerCritical() > 0) f.add(r.getContainerCritical() + " critical container vulnerability(ies)");
        return f;
    }

    private ReleaseView view(Release r) {
        return new ReleaseView(r, gateFailures(r));
    }

    private Release find(String version) {
        return releaseRepository.findByVersion(version).orElseThrow(() -> new AfriException("Release " + version + " not found", ResponseEnum.NOT_FOUND));
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
