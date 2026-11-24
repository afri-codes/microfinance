package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.loans.entities.Loan;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.loans.entities.MoratoriumBatch;
import tz.com.microfinace.loans.entities.RestructureType;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.loans.repositories.LoanRepository;
import tz.com.microfinace.loans.repositories.MoratoriumBatchRepository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static tz.com.microfinace.loans.services.LoanApplicationServiceImpl.requireTenant;

/**
 * Bulk moratorium (BP-24 trigger "disaster/seasonal event"): every active loan in the chosen branches (and product)
 * that was no more than N days late gets the same pause. Proposed with the reason and evidence, previewed, approved by
 * someone else; each loan is applied in its own transaction so one failure does not stop the rest.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MoratoriumService {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final MoratoriumBatchRepository batchRepository;
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final RestructureService restructureService;
    private final PlatformTransactionManager transactionManager;

    public record BatchRequest(RestructureType type, int periods, String reason, UUID evidenceFileId, Boolean regulatoryRelief, List<UUID> branchIds,
                               UUID productId, Integer maxDpd) {
        public BatchRequest {
            regulatoryRelief = Boolean.TRUE.equals(regulatoryRelief);
        }
    }

    public record Candidate(UUID loanId, String loanNo, UUID branchId, int dpd, BigDecimal outstanding) {
    }

    public record Preview(MoratoriumBatch batch, int loans, BigDecimal outstanding, List<Candidate> sample) {
    }

    @Transactional
    public MoratoriumBatch propose(BatchRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || (r.type() != RestructureType.MORATORIUM_FULL && r.type() != RestructureType.MORATORIUM_PRINCIPAL)) {
            throw new AfriException("A bulk moratorium is MORATORIUM_FULL or MORATORIUM_PRINCIPAL", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.periods() < 1 || r.periods() > 6) throw new AfriException("A moratorium is for 1 to 6 instalment periods", ResponseEnum.VALIDATION_ERROR);
        if (r.reason() == null || r.reason().isBlank()) throw new AfriException("Record the event (e.g. floods in Kilosa, BoT circular)", ResponseEnum.VALIDATION_ERROR);
        MoratoriumBatch b = new MoratoriumBatch();
        b.setTenantId(tenantId);
        b.setBatchNo(DocumentNumbers.next("MB", no -> batchRepository.existsByTenantIdAndBatchNo(tenantId, no)));
        b.setType(r.type());
        b.setPeriods(r.periods());
        b.setReason(r.reason().trim());
        b.setEvidenceFileId(r.evidenceFileId());
        b.setRegulatoryRelief(r.regulatoryRelief());
        b.setBranchIds(r.branchIds() == null || r.branchIds().isEmpty() ? null : String.join(",", r.branchIds().stream().map(UUID::toString).toList()));
        b.setProductId(r.productId());
        b.setMaxDpd(Optional.ofNullable(r.maxDpd()).orElse(30));
        b.setCreatedBy(ctx.userId());
        b = batchRepository.save(b);
        log.info("MORATORIUM_PROPOSED {}: {} x{} for {} loans, by {}", b.getBatchNo(), b.getType(), b.getPeriods(), candidates(b).size(), ctx.userId());
        return b;
    }

    @Transactional(readOnly = true)
    public Preview preview(UUID id, AuthContext ctx) {
        MoratoriumBatch b = find(id, ctx);
        List<Candidate> all = candidates(b);
        return new Preview(b, all.size(), all.stream().map(Candidate::outstanding).reduce(BigDecimal.ZERO, BigDecimal::add), all.stream().limit(50).toList());
    }

    @Transactional(readOnly = true)
    public List<MoratoriumBatch> list(AuthContext ctx) {
        return batchRepository.findByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    /** Not transactional itself: each loan commits on its own. */
    public MoratoriumBatch decide(UUID id, boolean approve, String comment, AuthContext ctx) {
        MoratoriumBatch b = find(id, ctx);
        if (b.getStatus() != MoratoriumBatch.Status.PROPOSED) throw new AfriException("The batch is " + b.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(b.getCreatedBy(), ctx.userId());
        b.setDecidedBy(ctx.userId());
        b.setDecidedAt(LocalDateTime.now());
        b.setDecisionComment(comment == null || comment.isBlank() ? null : comment.trim());
        if (!approve) {
            b.setStatus(MoratoriumBatch.Status.REJECTED);
            return batchRepository.save(b);
        }
        TransactionTemplate each = new TransactionTemplate(transactionManager);
        each.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        int applied = 0;
        List<Map<String, String>> skipped = new ArrayList<>();
        for (Candidate c : candidates(b)) {
            try {
                each.executeWithoutResult(status -> {
                    Loan loan = loanRepository.findById(c.loanId()).orElseThrow();
                    restructureService.applyBatch(loan, b.getType(), b.getPeriods(), b.getReason(), b.getEvidenceFileId(), b.getId(), b.isRegulatoryRelief(),
                            b.getCreatedBy(), ctx.userId());
                });
                applied++;
            } catch (RuntimeException e) {
                skipped.add(Map.of("loanNo", c.loanNo(), "reason", String.valueOf(e.getMessage())));
                log.warn("MORATORIUM_SKIPPED {} {}: {}", b.getBatchNo(), c.loanNo(), e.getMessage());
            }
        }
        b.setStatus(MoratoriumBatch.Status.APPLIED);
        b.setLoansApplied(applied);
        b.setLoansSkipped(skipped.size());
        b.setSkipped(skipped.isEmpty() ? null : JSON.writeValueAsString(skipped));
        log.info("MORATORIUM_APPLIED {}: {} loans, {} skipped, approved by {}", b.getBatchNo(), applied, skipped.size(), ctx.userId());
        return batchRepository.save(b);
    }

    private List<Candidate> candidates(MoratoriumBatch b) {
        Set<UUID> branches = b.getBranchIds() == null ? Set.of()
                : new HashSet<>(Arrays.stream(b.getBranchIds().split(",")).map(UUID::fromString).toList());
        List<Candidate> out = new ArrayList<>();
        for (Loan l : loanRepository.findByTenantIdAndStatus(b.getTenantId(), LoanStatus.ACTIVE)) {
            if (!branches.isEmpty() && !branches.contains(l.getBranchId())) continue;
            if (b.getProductId() != null && !b.getProductId().equals(l.getProductId())) continue;
            if (l.getDpd() > b.getMaxDpd()) continue;
            BigDecimal owed = instalmentRepository.findByLoanIdOrderByNumber(l.getId()).stream().map(i -> i.totalOutstanding()).reduce(BigDecimal.ZERO, BigDecimal::add);
            out.add(new Candidate(l.getId(), l.getLoanNo(), l.getBranchId(), l.getDpd(), owed));
        }
        out.sort(Comparator.comparing(Candidate::loanNo));
        return out;
    }

    private MoratoriumBatch find(UUID id, AuthContext ctx) {
        return batchRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Batch not found", ResponseEnum.NOT_FOUND));
    }
}
