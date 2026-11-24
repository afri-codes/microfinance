package tz.com.microfinace.audit.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.audit.entities.AuditChain;
import tz.com.microfinace.audit.entities.AuditRecord;
import tz.com.microfinace.audit.repositories.AuditChainRepository;
import tz.com.microfinace.audit.repositories.AuditRecordRepository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Links new audit records into their tenant's hash chain, in insertion order. Done by one job instead of by each
 * writer, so busy tenants do not queue on the chain head; a record committed late simply takes the next position.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditSealer {
    public static final String PLATFORM = "PLATFORM";
    static final int BATCH = 1000;

    private final AuditRecordRepository recordRepository;
    private final AuditChainRepository chainRepository;
    private final JdbcTemplate jdbcTemplate;

    @Scheduled(fixedDelayString = "${audit.seal.delay-ms:30000}", initialDelayString = "${audit.seal.initial-delay-ms:20000}")
    @SchedulerLock(name = "auditSeal", lockAtMostFor = "PT10M")
    public void job() {
        int total = 0, sealed;
        do {
            sealed = seal();
            total += sealed;
        } while (sealed == BATCH);
        if (total > 0) log.debug("Sealed {} audit records", total);
    }

    /** Seals the next batch (up to 1,000); returns how many were sealed. */
    @Transactional
    public int seal() {
        List<AuditRecord> batch = recordRepository.findTop1000BySealedFalseOrderByIdAsc();
        Map<String, AuditChain> heads = new HashMap<>();
        for (AuditRecord r : batch) {
            AuditChain head = heads.computeIfAbsent(key(r.getTenantId()), k -> chainRepository.findById(k).orElseGet(() -> new AuditChain(k)));
            long index = head.getLastIndex() + 1;
            r.setChainIndex(index);
            r.setPrevHash(head.getLastHash());
            r.setHash(AuditHashing.hash(head.getLastHash(), index, r));
            r.setSealed(true);
            head.setLastIndex(index);
            head.setLastHash(r.getHash());
        }
        // one JDBC batch: row-by-row updates fell 19,000 records behind during a pilot's end-of-day catch-up
        jdbcTemplate.batchUpdate("update audit_records set chain_index = ?, prev_hash = ?, hash = ?, sealed = true where id = ? and sealed = false",
                batch.stream().map(r -> new Object[]{r.getChainIndex(), r.getPrevHash(), r.getHash(), r.getId()}).toList());
        chainRepository.saveAll(heads.values());
        return batch.size();
    }

    public static String key(UUID tenantId) {
        return tenantId == null ? PLATFORM : tenantId.toString();
    }
}
