package tz.com.microfinace.migration.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.migration.dto.CreateMigrationRequest;
import tz.com.microfinace.migration.dto.MigrationReport;
import tz.com.microfinace.migration.dto.MigrationResponse;
import tz.com.microfinace.migration.dto.MigrationRowResponse;
import tz.com.microfinace.migration.entities.*;
import tz.com.microfinace.migration.repositories.MigrationBatchRepository;
import tz.com.microfinace.migration.repositories.MigrationRowRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Data migration for an institution moving from a legacy system (E-19, FR-TEN-14, BP-01): upload the templates, run a
 * trial load and read its reconciliation, have a second person sign it off, then cut over. The trial load is the real
 * load rolled back; the cut-over runs it again and commits only when every row loads, so a batch is all or nothing.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MigrationService {
    private static final Set<MigrationStatus> OPEN = EnumSet.of(MigrationStatus.DRAFT, MigrationStatus.CHECKED, MigrationStatus.APPROVED);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final MigrationBatchRepository batchRepository;
    private final MigrationRowRepository rowRepository;
    private final MigrationLoader loader;
    private final PlatformTransactionManager transactionManager;

    public MigrationResponse create(CreateMigrationRequest request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return tx().execute(s -> {
            if (batchRepository.existsByTenantIdAndStatusIn(tenantId, OPEN)) {
                throw new AfriException("Finish or cancel the open migration first", ResponseEnum.VALIDATION_ERROR);
            }
            MigrationBatch b = new MigrationBatch();
            b.setTenantId(tenantId);
            b.setName(request.name().trim());
            b.setCutOverDate(request.cutOverDate());
            b.setStatus(MigrationStatus.DRAFT);
            b.setCreatedBy(ctx.userId());
            return response(batchRepository.save(b));
        });
    }

    /** Replaces the batch's file of this kind; a checked or approved batch goes back to DRAFT. */
    public MigrationResponse upload(UUID batchId, MigrationKind kind, String csv, AuthContext ctx) {
        return upload(batchId, kind, csv, false, ctx);
    }

    /**
     * Replaces the batch's file of this kind, or with append adds another part of it (a file above the line limit is
     * split and sent in parts; the parts' rows are numbered on from the previous part).
     */
    public MigrationResponse upload(UUID batchId, MigrationKind kind, String csv, boolean append, AuthContext ctx) {
        List<MigrationCsv.Line> lines = MigrationCsv.parse(kind, csv);
        return tx().execute(s -> {
            MigrationBatch b = open(batchId, ctx);
            int offset = 0;
            if (append) offset = rowRepository.lastRowNo(b.getId(), kind);
            else rowRepository.deleteKind(b.getId(), kind);
            List<MigrationRow> rows = new ArrayList<>();
            for (MigrationCsv.Line l : lines) {
                String ref = kind == MigrationKind.LOAN_SCHEDULE ? l.values().get("loan_ref")
                        : kind == MigrationKind.GL_BALANCE ? null : l.values().get("legacy_ref");
                rows.add(new MigrationRow(b.getId(), kind, offset + l.lineNo(), ref, JSON.writeValueAsString(l.values())));
            }
            rowRepository.saveAll(rows);
            backToDraft(b);
            log.info("Migration {}: {} {} line(s) uploaded by {}", b.getName(), rows.size(), kind, ctx.userId());
            return response(batchRepository.save(b));
        });
    }

    /** Trial load: every row through the real load, then rolled back; row outcomes and the reconciliation are kept. */
    public MigrationResponse check(UUID batchId, AuthContext ctx) {
        MigrationBatch b = tx().execute(s -> open(batchId, ctx));
        MigrationLoader.Result result;
        try {
            result = tx().execute(s -> {
                MigrationLoader.Result r = loader.load(b, rows(b.getId()), ctx, false);
                s.setRollbackOnly();
                return r;
            });
        } catch (RuntimeException e) {
            return failed(batchId, ctx, "The trial load stopped: " + e.getMessage(), e);
        }
        return tx().execute(s -> {
            MigrationBatch fresh = open(batchId, ctx);
            saveOutcomes(fresh.getId(), result.outcomes(), false);
            fresh.setReport(JSON.writeValueAsString(result.report()));
            fresh.setLastError(null);
            fresh.setCheckedBy(ctx.userId());
            fresh.setCheckedAt(LocalDateTime.now());
            fresh.setApprovedBy(null);
            fresh.setApprovedAt(null);
            fresh.setStatus(result.report().clean() ? MigrationStatus.CHECKED : MigrationStatus.DRAFT);
            return response(batchRepository.save(fresh));
        });
    }

    /** Business sign-off of the checked reconciliation, by someone other than whoever ran the check. */
    public MigrationResponse approve(UUID batchId, String comment, AuthContext ctx) {
        return tx().execute(s -> {
            MigrationBatch b = find(batchId, ctx);
            if (b.getStatus() != MigrationStatus.CHECKED) {
                throw new AfriException("Only a checked migration with a clean reconciliation can be signed off; it is " + b.getStatus(),
                        ResponseEnum.VALIDATION_ERROR);
            }
            AccessChangeRequest.requireDifferent(b.getCheckedBy(), ctx.userId());
            b.setStatus(MigrationStatus.APPROVED);
            b.setApprovedBy(ctx.userId());
            b.setApprovedAt(LocalDateTime.now());
            b.setApprovalComment(comment);
            return response(batchRepository.save(b));
        });
    }

    /**
     * Cut-over: loads the approved batch and commits. If any row fails now (data changed since the check), nothing is
     * kept and the batch goes back to DRAFT with the row errors.
     */
    public MigrationResponse cutOver(UUID batchId, AuthContext ctx) {
        MigrationBatch b = tx().execute(s -> find(batchId, ctx));
        if (b.getStatus() != MigrationStatus.APPROVED) {
            throw new AfriException("Only a signed-off migration can be cut over; it is " + b.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        if (b.getCutOverDate().isAfter(LocalDate.now())) {
            throw new AfriException("The cut-over date " + b.getCutOverDate() + " has not come yet", ResponseEnum.VALIDATION_ERROR);
        }
        MigrationLoader.Result[] holder = new MigrationLoader.Result[1];
        MigrationResponse done;
        try {
            done = tx().execute(s -> {
                MigrationBatch locked = find(batchId, ctx);
                if (locked.getStatus() != MigrationStatus.APPROVED) {
                    throw new AfriException("The migration is " + locked.getStatus(), ResponseEnum.VALIDATION_ERROR);
                }
                MigrationLoader.Result r = loader.load(locked, rows(locked.getId()), ctx, true);
                holder[0] = r;
                if (!r.report().clean() || r.journalId() == null && r.outcomes().values().stream().anyMatch(o -> o.recordId() != null)) {
                    s.setRollbackOnly();
                    return null;
                }
                saveOutcomes(locked.getId(), r.outcomes(), true);
                locked.setStatus(MigrationStatus.COMPLETED);
                locked.setCompletedBy(ctx.userId());
                locked.setCompletedAt(LocalDateTime.now());
                locked.setJournalEntryId(r.journalId());
                locked.setReport(JSON.writeValueAsString(r.report()));
                locked.setLastError(null);
                return response(batchRepository.save(locked));
            });
        } catch (RuntimeException e) {
            return failed(batchId, ctx, "The cut-over stopped and nothing was kept: " + e.getMessage(), e);
        }
        if (done != null) {
            log.info("Migration {} cut over by {}: journal {}", b.getName(), ctx.userId(), holder[0].report().journalEntryNo());
            return done;
        }
        MigrationLoader.Result r = holder[0];
        return tx().execute(s -> {
            MigrationBatch fresh = find(batchId, ctx);
            saveOutcomes(fresh.getId(), r.outcomes(), false);
            fresh.setReport(JSON.writeValueAsString(r.report()));
            fresh.setLastError("The cut-over found problems and nothing was kept; fix them and check again");
            backToDraft(fresh);
            return response(batchRepository.save(fresh));
        });
    }

    public MigrationResponse cancel(UUID batchId, AuthContext ctx) {
        return tx().execute(s -> {
            MigrationBatch b = open(batchId, ctx);
            b.setStatus(MigrationStatus.CANCELLED);
            return response(batchRepository.save(b));
        });
    }

    public MigrationResponse get(UUID batchId, AuthContext ctx) {
        return tx().execute(s -> response(find(batchId, ctx)));
    }

    public List<MigrationResponse> list(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return tx().execute(s -> batchRepository.findByTenantIdOrderByCreatedAtDesc(tenantId).stream().map(this::response).toList());
    }

    public Page<MigrationRowResponse> rows(UUID batchId, MigrationKind kind, RowStatus status, Pageable pageable, AuthContext ctx) {
        return tx().execute(s -> {
            find(batchId, ctx);
            return rowRepository.search(batchId, kind, status, pageable).map(MigrationRowResponse::of);
        });
    }

    /** Legacy reference → new number of every loaded customer, account and loan, for the institution's records. */
    public String mappingCsv(UUID batchId, AuthContext ctx) {
        return tx().execute(s -> {
            MigrationBatch b = find(batchId, ctx);
            if (b.getStatus() != MigrationStatus.COMPLETED) {
                throw new AfriException("The mapping exists once the migration is cut over", ResponseEnum.VALIDATION_ERROR);
            }
            StringBuilder csv = new StringBuilder("kind,legacy_ref,new_number,record_id\r\n");
            for (MigrationRow r : rowRepository.findByBatchIdOrderByKindAscRowNoAsc(batchId)) {
                if (r.getKind() == MigrationKind.LOAN_SCHEDULE || r.getKind() == MigrationKind.GL_BALANCE) continue;
                csv.append(String.join(",", r.getKind().name(), MigrationCsv.cell(r.getLegacyRef()), MigrationCsv.cell(r.getRecordNo()),
                        String.valueOf(r.getRecordId()))).append("\r\n");
            }
            return csv.toString();
        });
    }

    // ---------------------------------------------------------------- helpers

    private List<MigrationLoader.RowData> rows(UUID batchId) {
        return rowRepository.findByBatchIdOrderByKindAscRowNoAsc(batchId).stream().map(r -> new MigrationLoader.RowData(r.getId(), r.getKind(),
                r.getRowNo(), r.getLegacyRef(), JSON.readValue(r.getData(), new TypeReference<LinkedHashMap<String, String>>() {
        }))).toList();
    }

    private void saveOutcomes(UUID batchId, Map<UUID, MigrationLoader.Outcome> outcomes, boolean loaded) {
        List<MigrationRow> rows = rowRepository.findByBatchIdOrderByKindAscRowNoAsc(batchId);
        for (MigrationRow r : rows) {
            MigrationLoader.Outcome o = outcomes.get(r.getId());
            if (o == null) continue;
            r.setStatus(o.status() == RowStatus.VALID && loaded ? RowStatus.LOADED : o.status());
            r.setError(o.error());
            // a trial load's ids were rolled back; only the cut-over's are real
            r.setRecordId(loaded ? o.recordId() : null);
            r.setRecordNo(loaded ? o.recordNo() : null);
        }
        rowRepository.saveAll(rows);
    }

    private MigrationResponse failed(UUID batchId, AuthContext ctx, String message, RuntimeException e) {
        log.warn("Migration {}: {}", batchId, message, e);
        return tx().execute(s -> {
            MigrationBatch fresh = find(batchId, ctx);
            fresh.setLastError(message.length() > 2000 ? message.substring(0, 2000) : message);
            backToDraft(fresh);
            return response(batchRepository.save(fresh));
        });
    }

    private static void backToDraft(MigrationBatch b) {
        if (b.getStatus() == MigrationStatus.CHECKED || b.getStatus() == MigrationStatus.APPROVED) {
            b.setStatus(MigrationStatus.DRAFT);
            b.setApprovedBy(null);
            b.setApprovedAt(null);
        }
    }

    private MigrationBatch open(UUID batchId, AuthContext ctx) {
        MigrationBatch b = find(batchId, ctx);
        if (!OPEN.contains(b.getStatus())) throw new AfriException("The migration is " + b.getStatus(), ResponseEnum.VALIDATION_ERROR);
        return b;
    }

    private MigrationBatch find(UUID batchId, AuthContext ctx) {
        return batchRepository.findByIdAndTenantId(batchId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Migration not found", ResponseEnum.NOT_FOUND));
    }

    private MigrationResponse response(MigrationBatch b) {
        Map<String, Long> files = new LinkedHashMap<>();
        for (MigrationKind k : MigrationKind.values()) files.put(k.name(), rowRepository.countByBatchIdAndKind(b.getId(), k));
        return new MigrationResponse(b.getId(), b.getName(), b.getCutOverDate(), b.getStatus(), files, b.getCreatedBy(), b.getCreatedAt(),
                b.getCheckedBy(), b.getCheckedAt(), b.getApprovedBy(), b.getApprovedAt(), b.getApprovalComment(), b.getCompletedBy(),
                b.getCompletedAt(), b.getJournalEntryId(), b.getLastError(), b.getReport() == null ? null : JSON.readValue(b.getReport(), MigrationReport.class));
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Migrations load an institution's books; sign in as its staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
