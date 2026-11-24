package tz.com.microfinace.opsGovernance.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.opsGovernance.entities.*;
import tz.com.microfinace.opsGovernance.repositories.IncidentRepository;
import tz.com.microfinace.opsGovernance.repositories.TrustDocumentRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

/**
 * The trust portal (BP-77 step 6): institutions download certificates, reports, the pen-test summary and the
 * sub-processor list, and see uptime history and control status; and the status page every signed-in user sees.
 */
@Service
@RequiredArgsConstructor
public class TrustService {
    private final TrustDocumentRepository documentRepository;
    private final IncidentRepository incidentRepository;
    private final ControlService controlService;
    private final FileService fileService;

    public record DocumentRequest(TrustDocument.Type type, String title, UUID fileId, LocalDate validFrom, LocalDate validUntil, boolean published) {
    }

    /** Tier 1 availability in a month from availability incidents on tier 1 services. */
    public record Uptime(YearMonth month, long downtimeMinutes, BigDecimal uptimePercent) {
    }

    public record Portal(List<TrustDocument> documents, List<Uptime> tier1Uptime, List<ControlService.FrameworkSummary> frameworks) {
    }

    public record ComponentStatus(PlatformComponent component, ServiceTier tier, String status) {
    }

    public record StatusPage(String overall, List<ComponentStatus> components, List<String> messages) {
    }

    @Transactional
    public TrustDocument add(DocumentRequest r, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        if (r == null || r.type() == null || r.title() == null || r.title().isBlank() || r.fileId() == null) {
            throw new AfriException("Give the type, title and file", ResponseEnum.VALIDATION_ERROR);
        }
        if (fileService.getFileById(r.fileId().toString(), ctx) == null) throw new AfriException("Upload the document first", ResponseEnum.NOT_FOUND);
        TrustDocument d = new TrustDocument();
        d.setType(r.type());
        d.setTitle(r.title().trim());
        d.setFileId(r.fileId());
        d.setValidFrom(r.validFrom());
        d.setValidUntil(r.validUntil());
        d.setPublished(r.published());
        d.setCreatedBy(ctx.userId());
        return documentRepository.save(d);
    }

    @Transactional
    public TrustDocument publish(UUID id, boolean published, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        TrustDocument d = documentRepository.findById(id).orElseThrow(() -> new AfriException("Document not found", ResponseEnum.NOT_FOUND));
        d.setPublished(published);
        return documentRepository.save(d);
    }

    @Transactional(readOnly = true)
    public List<TrustDocument> all(AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        return documentRepository.findAllByOrderByTypeAscCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public Portal portal() {
        LocalDate today = LocalDate.now();
        List<TrustDocument> docs = documentRepository.findByPublishedTrueOrderByType().stream()
                .filter(d -> d.getValidUntil() == null || !d.getValidUntil().isBefore(today)).toList();
        return new Portal(docs, uptime(12), controlService.frameworks());
    }

    /** A published, valid document's file (read as the platform, which owns it). */
    @Transactional(readOnly = true)
    public tz.com.microfinace.DocumentManagement.dto.FileMetaData download(UUID id) {
        TrustDocument d = documentRepository.findById(id).filter(TrustDocument::isPublished)
                .filter(x -> x.getValidUntil() == null || !x.getValidUntil().isBefore(LocalDate.now()))
                .orElseThrow(() -> new AfriException("Document not found", ResponseEnum.NOT_FOUND));
        return fileService.downloadBase64File(d.getFileId().toString(), IntegrityCheck.SYSTEM);
    }

    List<Uptime> uptime(int months) {
        YearMonth now = YearMonth.now();
        YearMonth first = now.minusMonths(months - 1L);
        List<Incident> outages = incidentRepository.findByCategoryAndStartedAtAfter(IncidentCategory.AVAILABILITY, first.atDay(1).atStartOfDay().minusDays(31)).stream()
                .filter(i -> i.getComponent().tier() == ServiceTier.TIER_1).toList();
        List<Uptime> out = new ArrayList<>();
        for (YearMonth m = first; !m.isAfter(now); m = m.plusMonths(1)) {
            LocalDateTime from = m.atDay(1).atStartOfDay(), to = m.equals(now) ? LocalDateTime.now() : m.plusMonths(1).atDay(1).atStartOfDay();
            // overlapping outages count once
            List<LocalDateTime[]> spans = new ArrayList<>();
            for (Incident i : outages) {
                LocalDateTime s = max(i.getStartedAt(), from), e = min(i.getResolvedAt() == null ? LocalDateTime.now() : i.getResolvedAt(), to);
                if (e.isAfter(s)) spans.add(new LocalDateTime[]{s, e});
            }
            spans.sort(Comparator.comparing(x -> x[0]));
            long down = 0;
            LocalDateTime cursor = from;
            for (LocalDateTime[] sp : spans) {
                LocalDateTime s = max(sp[0], cursor);
                if (sp[1].isAfter(s)) {
                    down += Duration.between(s, sp[1]).toMinutes();
                    cursor = sp[1];
                }
            }
            long total = Math.max(1, Duration.between(from, to).toMinutes());
            out.add(new Uptime(m, down, BigDecimal.valueOf(100.0 * (total - down) / total).setScale(3, RoundingMode.HALF_UP)));
        }
        return out;
    }

    /** OPERATIONAL, DEGRADED or OUTAGE per service from the open availability and payment incidents; only their public messages. */
    @Transactional(readOnly = true)
    public StatusPage status() {
        List<Incident> open = incidentRepository.findByStatusNotOrderByDetectedAtDesc(IncidentStatus.CLOSED).stream()
                .filter(i -> i.getStatus() == IncidentStatus.OPEN || i.getStatus() == IncidentStatus.MITIGATED).toList();
        List<ComponentStatus> components = new ArrayList<>();
        String overall = "OPERATIONAL";
        for (PlatformComponent c : PlatformComponent.values()) {
            String s = "OPERATIONAL";
            for (Incident i : open) {
                if (i.getComponent() != c || !(i.getCategory() == IncidentCategory.AVAILABILITY || i.getCategory() == IncidentCategory.PAYMENT
                        || i.getCategory() == IncidentCategory.THIRD_PARTY)) continue;
                s = i.getStatus() == IncidentStatus.OPEN && i.getSeverity() <= 2 ? "OUTAGE" : "OUTAGE".equals(s) ? s : "DEGRADED";
            }
            if ("OUTAGE".equals(s)) overall = "OUTAGE";
            else if ("DEGRADED".equals(s) && "OPERATIONAL".equals(overall)) overall = "DEGRADED";
            components.add(new ComponentStatus(c, c.tier(), s));
        }
        List<String> messages = open.stream().filter(i -> i.getPublicMessage() != null).map(i -> i.getComponent() + ": " + i.getPublicMessage()).toList();
        return new StatusPage(overall, components, messages);
    }

    private static LocalDateTime max(LocalDateTime a, LocalDateTime b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalDateTime min(LocalDateTime a, LocalDateTime b) {
        return a.isBefore(b) ? a : b;
    }
}
