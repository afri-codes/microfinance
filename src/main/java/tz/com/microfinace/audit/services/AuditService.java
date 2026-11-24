package tz.com.microfinace.audit.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.audit.dto.AuditRecordResponse;
import tz.com.microfinace.audit.dto.ChainVerification;
import tz.com.microfinace.audit.entities.AuditChain;
import tz.com.microfinace.audit.entities.AuditRecord;
import tz.com.microfinace.audit.repositories.AuditChainRepository;
import tz.com.microfinace.audit.repositories.AuditRecordRepository;
import tz.com.microfinace.auth.services.AuthContext;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Audit search, record timelines and chain verification (BP-41); sign-in records (FR: audit for every login). */
@Service
@RequiredArgsConstructor
public class AuditService {
    private static final int CHAIN_PAGE = 1000;

    private final AuditRecordRepository recordRepository;
    private final AuditChainRepository chainRepository;
    private final AuditWriter auditWriter;
    /** Verified records are detached: with open-session-in-view a whole chain would otherwise stay in the request's session and slow every later flush. */
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    public record Filter(String entityType, String entityId, UUID actorId, String action, String operation, LocalDate from, LocalDate to) {
    }

    /**
     * Institution staff search their institution's records; platform staff search the platform's own records, or an
     * institution's when they name it (support and investigations; their search is visible in the platform chain).
     */
    @Transactional(readOnly = true)
    public Page<AuditRecordResponse> search(Filter f, UUID tenantId, AuthContext ctx, Pageable pageable) {
        UUID scope = scope(tenantId, ctx);
        LocalDateTime from = (f.from() == null ? LocalDate.of(2000, 1, 1) : f.from()).atStartOfDay();
        LocalDateTime to = (f.to() == null ? LocalDate.now() : f.to()).plusDays(1).atStartOfDay();
        return recordRepository.search(scope == null, scope, blank(f.entityType()), blank(f.entityId()), f.actorId(), blank(f.action()),
                blank(f.operation()), from, to, pageable).map(AuditRecordResponse::of);
    }

    /** Every record of one entity, oldest first, as CSV: the forensic timeline of a customer, loan or user (BP-41). */
    @Transactional(readOnly = true)
    public String timelineCsv(String entityType, String entityId, UUID tenantId, AuthContext ctx) {
        if (blank(entityType) == null || blank(entityId) == null) {
            throw new AfriException("entityType and entityId are required", ResponseEnum.VALIDATION_ERROR);
        }
        UUID scope = scope(tenantId, ctx);
        List<AuditRecord> rows = recordRepository.search(scope == null, scope, entityType, entityId, null, null, null,
                LocalDate.of(2000, 1, 1).atStartOfDay(), LocalDate.now().plusDays(1).atStartOfDay(), PageRequest.of(0, 10_000)).getContent();
        StringBuilder csv = new StringBuilder("occurred_at,action,operation,actor_type,actor_id,ip,correlation_id,old_value,new_value,chain_index,hash\r\n");
        for (int i = rows.size() - 1; i >= 0; i--) {
            AuditRecord r = rows.get(i);
            csv.append(String.join(",", List.of(cell(r.getOccurredAt()), cell(r.getAction()), cell(r.getOperation()), cell(r.getActorType()),
                    cell(r.getActorId()), cell(r.getIp()), cell(r.getCorrelationId()), cell(r.getOldValue()), cell(r.getNewValue()),
                    cell(r.getChainIndex()), cell(r.getHash())))).append("\r\n");
        }
        // "Watermarked": the file names who exported it and when; the export itself is audited by the request interceptor
        csv.append("# exported by ").append(ctx.userId()).append(" at ").append(LocalDateTime.now()).append("\r\n");
        return csv.toString();
    }

    /** Re-computes the chain from its first record; any edited, removed or re-ordered record breaks it. */
    @Transactional(readOnly = true)
    public ChainVerification verify(UUID tenantId, AuthContext ctx) {
        UUID scope = scope(tenantId, ctx);
        boolean platform = scope == null;
        String prev = AuditChain.GENESIS;
        long expected = 1, verified = 0;
        List<AuditRecord> page;
        do {
            page = recordRepository.chain(platform, scope, expected - 1, PageRequest.of(0, CHAIN_PAGE));
            for (AuditRecord r : page) {
                String problem = r.getChainIndex() != expected ? "record " + expected + " is missing"
                        : !prev.equals(r.getPrevHash()) ? "the link to the previous record does not match"
                        : !AuditHashing.hash(prev, expected, r).equals(r.getHash()) ? "the record's content does not match its hash" : null;
                if (problem != null) {
                    return new ChainVerification(scope, false, verified, recordRepository.countUnsealed(platform, scope), expected, r.getId(), problem, null);
                }
                prev = r.getHash();
                expected++;
                verified++;
                if (entityManager != null) entityManager.detach(r);
            }
        } while (page.size() == CHAIN_PAGE);
        AuditChain head = chainRepository.findById(AuditSealer.key(scope)).orElse(null);
        if (head != null && head.getLastIndex() != verified) {
            return new ChainVerification(scope, false, verified, recordRepository.countUnsealed(platform, scope), verified + 1, null,
                    "the chain head says " + head.getLastIndex() + " records but " + verified + " were found (records removed at the end)", null);
        }
        return new ChainVerification(scope, true, verified, recordRepository.countUnsealed(platform, scope), null, null, null, prev);
    }

    /** Sign-in outcome (BP-01): success with the user, failure with the email tried and why. */
    public void login(UUID tenantId, UUID userId, String email, boolean success, String reason) {
        auditWriter.write(new AuditWriter.Entry(tenantId, success ? "LOGIN_SUCCESS" : "LOGIN_FAILED", "User", userId == null ? null : userId.toString(),
                null, tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(
                        reason == null ? Map.of("email", email) : Map.of("email", email, "reason", reason))));
    }

    private static UUID scope(UUID requested, AuthContext ctx) {
        if (!ctx.isPlatform()) {
            if (requested != null && !requested.equals(ctx.tenantId())) {
                throw new AfriException("Audit records of another institution are not visible", ResponseEnum.FORBIDDEN);
            }
            return ctx.tenantId();
        }
        return requested;
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String cell(Object value) {
        String s = value == null ? "" : value.toString();
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }
}
