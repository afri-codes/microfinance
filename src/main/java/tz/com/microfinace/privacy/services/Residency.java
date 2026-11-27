package tz.com.microfinace.privacy.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.privacy.entities.RegionMove;
import tz.com.microfinace.privacy.entities.ResidencyAttestation;
import tz.com.microfinace.privacy.repositories.RegionMoveRepository;
import tz.com.microfinace.privacy.repositories.ResidencyAttestationRepository;
import tz.com.microfinace.tenant.entities.Tenant;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Data residency (BP-47). Which hosting regions each country allows (BR-27: {@code residency.allowed-regions.<CC>},
 * by default the country itself), enforced when an institution is created and when it moves; the region move as a
 * recorded procedure with a second approver, a write freeze, checksum verification and a destruction certificate; and
 * the quarterly attestation that each institution's stores are where they should be, with the list of those missing.
 */
@Slf4j
@Service
public class Residency {
    static final EnumSet<RegionMove.Status> FROZEN = EnumSet.of(RegionMove.Status.FROZEN, RegionMove.Status.COPIED, RegionMove.Status.VERIFIED);
    static final EnumSet<RegionMove.Status> OPEN = EnumSet.of(RegionMove.Status.REQUESTED, RegionMove.Status.APPROVED, RegionMove.Status.FROZEN,
            RegionMove.Status.COPIED, RegionMove.Status.VERIFIED, RegionMove.Status.SWITCHED);

    private final RegionMoveRepository moveRepository;
    private final ResidencyAttestationRepository attestationRepository;
    private final Environment environment;
    private final Map<UUID, long[]> frozenCache = new ConcurrentHashMap<>();
    @PersistenceContext
    private EntityManager entityManager;

    public Residency(RegionMoveRepository moveRepository, ResidencyAttestationRepository attestationRepository, Environment environment) {
        this.moveRepository = moveRepository;
        this.attestationRepository = attestationRepository;
        this.environment = environment;
    }

    /** BR-27: the regions a country's institutions may be hosted in. */
    public List<String> allowedRegions(String country) {
        String cc = country == null ? "" : country.trim().toUpperCase(Locale.ROOT);
        String configured = environment.getProperty("residency.allowed-regions." + cc);
        if (configured == null || configured.isBlank()) return List.of(cc);
        return Arrays.stream(configured.split(",")).map(s -> s.trim().toUpperCase(Locale.ROOT)).filter(s -> !s.isEmpty()).toList();
    }

    /** Refuses a home region the country does not allow (BP-47 step 1). */
    public void requireAllowed(String country, String region) {
        if (region == null || region.isBlank()) throw new AfriException("Choose the home region where the institution's data is kept", ResponseEnum.VALIDATION_ERROR);
        List<String> allowed = allowedRegions(country);
        String r = region.trim().toUpperCase(Locale.ROOT);
        boolean configured = environment.getProperty("residency.allowed-regions." + (country == null ? "" : country.trim().toUpperCase(Locale.ROOT))) != null;
        // without configuration: the country itself or one of its own regions (TZ, TZ-DAR)
        if (!allowed.contains(r) && (configured || allowed.stream().noneMatch(a -> r.startsWith(a + "-")))) {
            throw new AfriException("Institutions of " + country + " may be hosted only in " + allowed, ResponseEnum.VALIDATION_ERROR);
        }
    }

    /** True while a move holds the institution's writes (checked on every staff write, cached for 30 seconds). */
    public boolean writesFrozen(UUID tenantId) {
        long[] c = frozenCache.get(tenantId);
        if (c != null && System.currentTimeMillis() - c[1] < 30_000) return c[0] == 1;
        boolean frozen = moveRepository.existsByTenantIdAndStatusIn(tenantId, FROZEN);
        frozenCache.put(tenantId, new long[]{frozen ? 1 : 0, System.currentTimeMillis()});
        return frozen;
    }

    // ---------------------------------------------------------------- region move (BP-47 step 5)

    public record MoveRequest(String toRegion, String reason) {
    }

    public record StepRequest(String note, String checksum, String certificate) {
    }

    @Transactional
    public RegionMove requestMove(UUID tenantId, MoveRequest r, AuthContext ctx) {
        requirePlatform(ctx);
        Tenant t = tenant(tenantId);
        if (r == null || r.reason() == null || r.reason().isBlank()) throw new AfriException("Give the reason (regulator requirement, institution's request)", ResponseEnum.VALIDATION_ERROR);
        requireAllowed(t.getCountryCode(), r.toRegion());
        if (r.toRegion().trim().equalsIgnoreCase(t.getHomeRegion())) throw new AfriException("The institution is already in " + t.getHomeRegion(), ResponseEnum.VALIDATION_ERROR);
        if (moveRepository.existsByTenantIdAndStatusIn(tenantId, OPEN)) throw new AfriException("A region move is already in progress", ResponseEnum.VALIDATION_ERROR);
        RegionMove m = new RegionMove();
        m.setTenantId(tenantId);
        m.setFromRegion(t.getHomeRegion());
        m.setToRegion(r.toRegion().trim().toUpperCase(Locale.ROOT));
        m.setReason(r.reason().trim());
        m.setCreatedBy(ctx.userId());
        log(m, ctx, "requested: " + m.getReason());
        return moveRepository.save(m);
    }

    /**
     * Moves the procedure one step on, in order: APPROVED (by someone other than the requester), FROZEN (writes held),
     * COPIED (source checksum), VERIFIED (target checksum must equal it), SWITCHED (the home region changes and writes
     * resume), OLD_COPIES_DESTROYED (with the destruction certificate). REJECTED ends it from REQUESTED.
     */
    @Transactional
    public RegionMove advance(UUID moveId, RegionMove.Status to, StepRequest r, AuthContext ctx) {
        requirePlatform(ctx);
        RegionMove m = moveRepository.findById(moveId).orElseThrow(() -> new AfriException("Region move not found", ResponseEnum.NOT_FOUND));
        RegionMove.Status from = m.getStatus();
        RegionMove.Status expected = switch (from) {
            case REQUESTED -> to == RegionMove.Status.REJECTED ? RegionMove.Status.REJECTED : RegionMove.Status.APPROVED;
            case APPROVED -> RegionMove.Status.FROZEN;
            case FROZEN -> RegionMove.Status.COPIED;
            case COPIED -> RegionMove.Status.VERIFIED;
            case VERIFIED -> RegionMove.Status.SWITCHED;
            case SWITCHED -> RegionMove.Status.OLD_COPIES_DESTROYED;
            default -> null;
        };
        if (expected == null || expected != to) throw new AfriException("From " + from + " the next step is " + expected, ResponseEnum.VALIDATION_ERROR);
        String note = r == null ? null : r.note();
        switch (to) {
            case APPROVED, REJECTED -> {
                AccessChangeRequest.requireDifferent(m.getCreatedBy(), ctx.userId());
                m.setApprovedBy(ctx.userId());
            }
            case COPIED -> m.setSourceChecksum(required(r == null ? null : r.checksum(), "the source checksum"));
            case VERIFIED -> {
                String target = required(r == null ? null : r.checksum(), "the target checksum");
                if (!target.equals(m.getSourceChecksum())) throw new AfriException("The copy's checksum differs from the source: copy again", ResponseEnum.VALIDATION_ERROR);
                m.setTargetChecksum(target);
            }
            case SWITCHED -> {
                Tenant t = tenant(m.getTenantId());
                t.setHomeRegion(m.getToRegion());
                entityManager.merge(t);
            }
            case OLD_COPIES_DESTROYED -> {
                m.setDestructionCertificate(required(r == null ? null : r.certificate(), "the destruction certificate reference"));
                m.setCompletedAt(LocalDateTime.now());
            }
            default -> {
            }
        }
        m.setStatus(to);
        log(m, ctx, to + (note == null || note.isBlank() ? "" : ": " + note.trim()));
        frozenCache.remove(m.getTenantId());
        log.info("REGION_MOVE {} of tenant {}: {} -> {} by {}", m.getId(), m.getTenantId(), from, to, ctx.userId());
        return moveRepository.save(m);
    }

    @Transactional(readOnly = true)
    public List<RegionMove> moves(UUID tenantId, AuthContext ctx) {
        requirePlatform(ctx);
        return moveRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    // ---------------------------------------------------------------- quarterly attestation

    public record AttestationRequest(String evidence) {
    }

    @Transactional
    public ResidencyAttestation attest(UUID tenantId, AttestationRequest r, AuthContext ctx) {
        requirePlatform(ctx);
        Tenant t = tenant(tenantId);
        String quarter = quarter(LocalDate.now());
        if (attestationRepository.existsByTenantIdAndQuarter(tenantId, quarter)) throw new AfriException("Already attested for " + quarter, ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.evidence() == null || r.evidence().trim().length() < 20) {
            throw new AfriException("Describe where the database, object storage, backups and logs are", ResponseEnum.VALIDATION_ERROR);
        }
        ResidencyAttestation a = new ResidencyAttestation();
        a.setTenantId(tenantId);
        a.setQuarter(quarter);
        a.setRegion(t.getHomeRegion());
        a.setEvidence(r.evidence().trim());
        a.setCreatedBy(ctx.userId());
        return attestationRepository.save(a);
    }

    /** Active institutions with no attestation for the current quarter. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> unattested(AuthContext ctx) {
        requirePlatform(ctx);
        String quarter = quarter(LocalDate.now());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object[] t : entityManager.createQuery("select t.id, t.code, t.homeRegion from Tenant t where t.status = tz.com.microfinace.tenant.entities.TenantStatus.ACTIVE",
                Object[].class).getResultList()) {
            if (!attestationRepository.existsByTenantIdAndQuarter((UUID) t[0], quarter)) {
                out.add(Map.of("tenantId", t[0], "code", t[1], "region", String.valueOf(t[2]), "quarter", quarter));
            }
        }
        return out;
    }

    static String quarter(LocalDate d) {
        return d.getYear() + "-Q" + ((d.getMonthValue() - 1) / 3 + 1);
    }

    private Tenant tenant(UUID tenantId) {
        Tenant t = entityManager.find(Tenant.class, tenantId);
        if (t == null) throw new AfriException("Institution not found", ResponseEnum.NOT_FOUND);
        return t;
    }

    private static void log(RegionMove m, AuthContext ctx, String line) {
        String entry = LocalDateTime.now().withNano(0) + " " + ctx.userId() + " " + line;
        m.setSteps(m.getSteps() == null ? entry : m.getSteps() + "\n" + entry);
    }

    private static String required(String v, String what) {
        if (v == null || v.isBlank()) throw new AfriException("Give " + what, ResponseEnum.VALIDATION_ERROR);
        return v.trim();
    }

    private static void requirePlatform(AuthContext ctx) {
        if (!ctx.isPlatform()) throw new AfriException("Data residency is managed by platform staff", ResponseEnum.FORBIDDEN);
    }
}
