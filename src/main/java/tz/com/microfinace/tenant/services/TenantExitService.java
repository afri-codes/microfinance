package tz.com.microfinace.tenant.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.keySecrets.dto.KeyOperationRequest;
import tz.com.microfinace.keySecrets.entities.KeyOperation;
import tz.com.microfinace.keySecrets.services.KeyManagementService;
import tz.com.microfinace.tenant.entities.TenantExit;
import tz.com.microfinace.tenant.repositories.TenantExitRepository;
import tools.jackson.databind.json.JsonMapper;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.sql.ResultSetMetaData;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Leaving the platform (BP-02 step 8). When a termination is approved, every row the institution owns is exported
 * (one CSV per table, plus a readable customers.csv with the encrypted personal fields decrypted) into a zip the
 * platform hands over; its SHA-256 is recorded. After {@code tenant.exit.retention-days} the data is purged: tables
 * linked to the institution only through a parent are emptied first, then the institution's tables, retried until
 * foreign keys allow. The audit trail (append-only, a legal record) and the platform's own billing records are kept.
 * A purge certificate lists what was deleted and kept, and destruction of the institution's data keys is requested
 * (dual control, BP-52), which makes any copy left in backups unreadable.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TenantExitService {
    /** Kept after the purge: the legal audit trail and the platform's own records of the relationship. */
    static final Set<String> KEPT = Set.of("audit_records", "audit_chains", "tenant_exits", "tenants", "tenant_billing", "subscription_invoices",
            "usage_records", "tenant_status_requests", "flyway_schema_history", "shedlock");
    static final AuthContext SYSTEM = new AuthContext(new UUID(0, 0), null, null, "SYSTEM");

    private final TenantExitRepository exitRepository;
    private final TenantService tenantService;
    private final JdbcTemplate jdbc;
    private final KeyManagementService keyManagement;
    @PersistenceContext
    private EntityManager entityManager;
    @Value("${tenant.exit.retention-days:365}")
    private int retentionDays = 365;
    @Value("${tenant.exit.export-dir:${file.upload-dir:/data/uploads}/tenant-exits}")
    private String exportDir;

    record Link(String child, String column, String parent) {
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(TenantLifecycleEvent e) {
        if (e.type() != TenantLifecycleEvent.Type.TERMINATED || exitRepository.findByTenantId(e.tenantId()).isPresent()) return;
        TenantExit x = new TenantExit();
        x.setTenantId(e.tenantId());
        x.setTenantCode(e.tenantCode());
        x.setPurgeAfter(LocalDate.now().plusDays(retentionDays));
        x.setCreatedBy(e.actorId());
        try {
            export(x);
            x.setStatus(TenantExit.Status.EXPORTED);
        } catch (Exception ex) {
            log.error("TENANT_EXIT export of {} failed", e.tenantCode(), ex);
            x.setStatus(TenantExit.Status.EXPORT_FAILED);
            x.setExportError(String.valueOf(ex.getMessage()));
        }
        exitRepository.save(x);
    }

    /** Platform staff run the export again (after a failure, or for a fresh copy before the purge). */
    @Transactional
    public TenantExit reexport(UUID tenantId, AuthContext ctx) {
        requirePlatform(ctx);
        TenantExit x = exitRepository.findByTenantId(tenantId).orElseThrow(() -> new AfriException("The institution is not terminated", ResponseEnum.NOT_FOUND));
        if (x.getStatus() == TenantExit.Status.PURGED) throw new AfriException("The data was purged on " + x.getPurgedAt(), ResponseEnum.VALIDATION_ERROR);
        try {
            export(x);
            x.setStatus(TenantExit.Status.EXPORTED);
            x.setExportError(null);
        } catch (Exception ex) {
            x.setStatus(TenantExit.Status.EXPORT_FAILED);
            x.setExportError(String.valueOf(ex.getMessage()));
        }
        return exitRepository.save(x);
    }

    @Transactional(readOnly = true)
    public TenantExit exit(UUID tenantId, AuthContext ctx) {
        requirePlatform(ctx);
        return exitRepository.findByTenantId(tenantId).orElseThrow(() -> new AfriException("The institution is not terminated", ResponseEnum.NOT_FOUND));
    }

    public Path exportFile(UUID tenantId, AuthContext ctx) {
        TenantExit x = exit(tenantId, ctx);
        if (x.getExportFile() == null || !Files.exists(Path.of(x.getExportFile()))) throw new AfriException("No export file is available", ResponseEnum.NOT_FOUND);
        return Path.of(x.getExportFile());
    }

    // ---------------------------------------------------------------- export

    void export(TenantExit x) throws Exception {
        Path dir = Path.of(exportDir);
        Files.createDirectories(dir);
        Path file = dir.resolve(x.getTenantCode() + "-" + LocalDate.now() + ".zip");
        long rows = 0;
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
            for (String table : tenantTables()) {
                rows += csv(zip, table + ".csv", "select * from " + quote(table) + " where tenant_id = ?", x.getTenantId());
            }
            for (Link l : childLinks()) {
                rows += csv(zip, l.child() + ".csv", "select c.* from " + quote(l.child()) + " c where c." + quote(l.column()) + " in (select id from "
                        + quote(l.parent()) + " where tenant_id = ?)", x.getTenantId());
            }
            readableCustomers(zip, x.getTenantId());
            zip.putNextEntry(new ZipEntry("README.txt"));
            zip.write(("Export of " + x.getTenantCode() + " made " + LocalDateTime.now() + ". One CSV per table; columns ending in _enc are encrypted"
                    + " with keys that will be destroyed after the purge. customers.csv has the customers' personal fields in readable form.\n").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        x.setExportFile(file.toString());
        x.setExportedRows(rows);
        x.setExportSha256(sha256(file));
        log.info("TENANT_EXIT {} exported: {} rows to {}", x.getTenantCode(), rows, file);
    }

    private long csv(ZipOutputStream zip, String name, String sql, UUID tenantId) throws IOException {
        zip.putNextEntry(new ZipEntry("tables/" + name));
        Writer w = new OutputStreamWriter(zip, StandardCharsets.UTF_8);
        long[] n = {0};
        jdbc.query(con -> {
            var ps = con.prepareStatement(sql);
            ps.setObject(1, tenantId);
            ps.setFetchSize(1000);
            return ps;
        }, rs -> {
            try {
                ResultSetMetaData md = rs.getMetaData();
                if (n[0] == 0) {
                    for (int i = 1; i <= md.getColumnCount(); i++) w.write((i > 1 ? "," : "") + cell(md.getColumnName(i)));
                    w.write("\n");
                }
                for (int i = 1; i <= md.getColumnCount(); i++) w.write((i > 1 ? "," : "") + cell(rs.getString(i)));
                w.write("\n");
                n[0]++;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        w.flush();
        zip.closeEntry();
        return n[0];
    }

    private void readableCustomers(ZipOutputStream zip, UUID tenantId) throws IOException {
        zip.putNextEntry(new ZipEntry("customers.csv"));
        Writer w = new OutputStreamWriter(zip, StandardCharsets.UTF_8);
        w.write("customer_no,type,status,first_name,middle_name,last_name,business_name,date_of_birth,id_number,phone,email\n");
        int page = 0;
        List<Customer> batch;
        do {
            batch = entityManager.createQuery("select c from Customer c where c.tenantId = :t order by c.customerNo", Customer.class)
                    .setParameter("t", tenantId).setFirstResult(page * 500).setMaxResults(500).getResultList();
            for (Customer c : batch) {
                w.write(String.join(",", cell(c.getCustomerNo()), cell(String.valueOf(c.getType())), cell(String.valueOf(c.getStatus())), cell(safe(c::getFirstName)),
                        cell(safe(c::getMiddleName)), cell(safe(c::getLastName)), cell(safe(c::getBusinessName)), cell(safe(() -> String.valueOf(c.getDateOfBirth()))),
                        cell(safe(c::getIdNumber)), cell(safe(c::getPhone)), cell(safe(c::getEmail))) + "\n");
            }
            entityManager.clear();
            page++;
        } while (batch.size() == 500);
        w.flush();
        zip.closeEntry();
    }

    // ---------------------------------------------------------------- purge

    @Scheduled(cron = "${tenant.exit.purge-cron:0 30 3 * * *}")
    @SchedulerLock(name = "tenantExitPurge", lockAtMostFor = "PT2H")
    public void purgeDue() {
        for (TenantExit x : exitRepository.findByStatusAndPurgeAfterBefore(TenantExit.Status.EXPORTED, LocalDate.now())) {
            try {
                purge(x);
            } catch (Exception e) {
                log.error("TENANT_EXIT purge of {} failed", x.getTenantCode(), e);
            }
        }
    }

    /** Deletes the institution's rows (each statement on its own, so a foreign-key refusal is retried after the others). */
    void purge(TenantExit x) throws Exception {
        Map<String, Long> deleted = new TreeMap<>();
        for (Link l : childLinks()) {
            int n = jdbc.update("delete from " + quote(l.child()) + " where " + quote(l.column()) + " in (select id from " + quote(l.parent()) + " where tenant_id = ?)",
                    x.getTenantId());
            deleted.merge(l.child(), (long) n, Long::sum);
        }
        Deque<String> pending = new ArrayDeque<>(tenantTables());
        for (int pass = 0; pass < 20 && !pending.isEmpty(); pass++) {
            int size = pending.size();
            for (int i = 0; i < size; i++) {
                String table = pending.poll();
                try {
                    int n = jdbc.update("delete from " + quote(table) + " where tenant_id = ?", x.getTenantId());
                    deleted.merge(table, (long) n, Long::sum);
                } catch (RuntimeException e) {
                    pending.add(table); // still referenced by a table not yet emptied
                }
            }
        }
        if (!pending.isEmpty()) throw new IllegalStateException("Could not empty " + pending + "; resolve the references and retry");
        Map<String, Object> certificate = new LinkedHashMap<>();
        certificate.put("tenantId", x.getTenantId().toString());
        certificate.put("tenantCode", x.getTenantCode());
        certificate.put("purgedAt", LocalDateTime.now().toString());
        certificate.put("exportSha256", x.getExportSha256());
        certificate.put("deletedRows", deleted);
        certificate.put("kept", Map.of("audit_records", "append-only legal audit trail; encrypted values become unreadable once the keys are destroyed",
                "billing", "the platform's own invoices and usage records"));
        String json = JsonMapper.builder().build().writeValueAsString(certificate);
        x.setPurgeCertificate(json);
        x.setCertificateSha256(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8))));
        x.setPurgedRows(deleted.values().stream().mapToLong(Long::longValue).sum());
        x.setPurgedAt(LocalDateTime.now());
        x.setStatus(TenantExit.Status.PURGED);
        exitRepository.save(x);
        try {
            keyManagement.request(new KeyOperationRequest(x.getTenantId().toString(), KeyOperation.Action.DESTROY,
                    "Purge of terminated institution " + x.getTenantCode() + " (certificate " + x.getCertificateSha256() + ")"), SYSTEM);
        } catch (AfriException e) {
            log.warn("TENANT_EXIT key destruction for {} not requested: {}", x.getTenantCode(), e.getMessage());
        }
        log.info("TENANT_EXIT {} purged: {} rows, certificate {}", x.getTenantCode(), x.getPurgedRows(), x.getCertificateSha256());
    }

    // ---------------------------------------------------------------- schema

    List<String> tenantTables() {
        return jdbc.queryForList("select c.table_name from information_schema.columns c join information_schema.tables t on t.table_schema = c.table_schema"
                + " and t.table_name = c.table_name where c.table_schema = current_schema() and c.column_name = 'tenant_id' and t.table_type = 'BASE TABLE'"
                + " order by c.table_name", String.class).stream().filter(t -> !KEPT.contains(t)).toList();
    }

    /** Tables without tenant_id whose rows belong to a row of a tenant table (join tables, line items). */
    List<Link> childLinks() {
        Set<String> tenantTables = new HashSet<>(tenantTables());
        return jdbc.query("select cl.relname as child, a.attname as col, pr.relname as parent from pg_constraint c"
                        + " join pg_class cl on c.conrelid = cl.oid join pg_class pr on c.confrelid = pr.oid"
                        + " join pg_attribute a on a.attrelid = c.conrelid and a.attnum = c.conkey[1]"
                        + " where c.contype = 'f' and cardinality(c.conkey) = 1 and cl.relnamespace = current_schema()::regnamespace",
                        (rs, i) -> new Link(rs.getString("child"), rs.getString("col"), rs.getString("parent"))).stream()
                .filter(l -> tenantTables.contains(l.parent()) && !tenantTables.contains(l.child()) && !KEPT.contains(l.child())).toList();
    }

    private static String quote(String identifier) {
        if (!identifier.matches("[a-z0-9_]+")) throw new IllegalArgumentException("Unexpected identifier " + identifier);
        return "\"" + identifier + "\"";
    }

    private static String cell(String v) {
        if (v == null) return "";
        return v.contains(",") || v.contains("\"") || v.contains("\n") ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }

    private static String safe(java.util.function.Supplier<String> s) {
        try {
            return s.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), md)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static void requirePlatform(AuthContext ctx) {
        if (!ctx.isPlatform()) throw new AfriException("Only platform staff manage institution exits", ResponseEnum.FORBIDDEN);
    }
}
