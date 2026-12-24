package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.services.CommitteeDirectory;
import tz.com.microfinace.loans.entities.ApplicationStatus;
import tz.com.microfinace.loans.entities.ApprovalBand;
import tz.com.microfinace.loans.entities.LoanApplication;
import tz.com.microfinace.loans.repositories.ApprovalBandRepository;
import tz.com.microfinace.loans.repositories.LoanApplicationRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * The loan approval matrix (BP-20): amount bands, each decided by one approver or a credit committee of a level
 * (branch, regional, head office, board) within a number of hours. Loans to insiders (the regulatory insider register)
 * always go to the board committee. Without bands the institution's single-approver limit applies as before (above it,
 * the branch's committee). A recommendation not decided in time is escalated once: logged, published, and listed
 * first in the approval queue.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApprovalMatrix {
    static final List<String> LEVELS = List.of(ApprovalBand.SINGLE, "BRANCH_CREDIT", "REGIONAL_CREDIT", "HEAD_OFFICE_CREDIT", "BOARD_CREDIT");
    static final String BOARD = "BOARD_CREDIT";
    static final int DEFAULT_SLA_HOURS = 48;

    private final ApprovalBandRepository bandRepository;
    private final LoanApplicationRepository applicationRepository;
    private final CommitteeDirectory committeeDirectory;
    private final LoanBook book;
    private final ApplicationEventPublisher eventPublisher;
    @PersistenceContext
    private EntityManager entityManager;

    public record BandRequest(BigDecimal fromAmount, BigDecimal toAmount, String level, Integer slaHours) {
    }

    /** Who decides an application: the level, its committee (empty for one approver) and how many hours they have. */
    public record Route(String level, Optional<CommitteeDirectory.CommitteeView> committee, int slaHours, boolean insider) {
    }

    /** An application waiting for a decision escalated past its time (for notification and reporting). */
    public record ApprovalEscalated(UUID tenantId, UUID applicationId, String applicationNo, String level, LocalDateTime dueAt) {
    }

    public record QueueItem(UUID applicationId, String applicationNo, UUID branchId, BigDecimal amount, String currency, String level,
                            LocalDateTime recommendedAt, LocalDateTime dueAt, boolean overdue, LocalDateTime escalatedAt) {
    }

    @Transactional(readOnly = true)
    public Route route(LoanApplication a) {
        boolean insider = insider(a.getTenantId(), a.getCustomerId());
        List<ApprovalBand> bands = bandRepository.findByTenantIdOrderByFromAmount(a.getTenantId());
        String level;
        int sla;
        if (insider) {
            level = BOARD;
            sla = bands.stream().filter(b -> BOARD.equals(b.getLevel())).map(ApprovalBand::getSlaHours).findFirst().orElse(DEFAULT_SLA_HOURS);
        } else if (bands.isEmpty()) {
            BigDecimal limit = book.settings(a.getTenantId()).getSingleApproverLimit();
            if (limit == null || a.getAmount().compareTo(limit) <= 0) return new Route(ApprovalBand.SINGLE, Optional.empty(), DEFAULT_SLA_HOURS, false);
            CommitteeDirectory.CommitteeView c = committeeDirectory.committeeFor(a.getTenantId(), a.getBranchId())
                    .orElseThrow(() -> new AfriException("Loans above " + limit.toPlainString() + " need a credit committee, and none covers this branch", ResponseEnum.VALIDATION_ERROR));
            return new Route("COMMITTEE", Optional.of(c), DEFAULT_SLA_HOURS, false);
        } else {
            ApprovalBand band = bands.stream().filter(b -> a.getAmount().compareTo(b.getFromAmount()) > 0 && (b.getToAmount() == null || a.getAmount().compareTo(b.getToAmount()) <= 0))
                    .findFirst().orElseThrow(() -> new AfriException("The approval matrix has no band for " + a.getAmount().toPlainString(), ResponseEnum.VALIDATION_ERROR));
            level = band.getLevel();
            sla = band.getSlaHours();
        }
        if (ApprovalBand.SINGLE.equals(level)) return new Route(level, Optional.empty(), sla, false);
        CommitteeDirectory.CommitteeView c = committeeDirectory.committeeOfType(a.getTenantId(), a.getBranchId(), level)
                .orElseThrow(() -> new AfriException((insider ? "A loan to an insider is decided by the board credit committee" : "This amount is decided by a " + level.replace('_', ' ').toLowerCase() + " committee")
                        + ", and none covers this branch", ResponseEnum.VALIDATION_ERROR));
        return new Route(level, Optional.of(c), sla, insider);
    }

    /** Called on recommendation: the level and the time the decision is due. */
    public void startClock(LoanApplication a) {
        Route r = route(a);
        LocalDateTime now = LocalDateTime.now();
        a.setRecommendedAt(now);
        a.setApprovalLevel(r.level());
        a.setDecisionDueAt(now.plusHours(r.slaHours()));
        a.setEscalatedAt(null);
    }

    /** Scheduled run of {@link #escalateOverdue()} on one pod at a time (ShedLock cannot lock a method that returns a value). */
    @Scheduled(cron = "${loans.approval-sla-cron:0 */15 * * * *}")
    @SchedulerLock(name = "approvalSlaEscalation", lockAtMostFor = "PT5M")
    @Transactional
    public void scheduledEscalateOverdue() {
        escalateOverdue();
    }

    /** Every 15 minutes: recommendations past their time are escalated once. */
    @Transactional
    public int escalateOverdue() {
        int n = 0;
        for (LoanApplication a : applicationRepository.findByStatusAndDecisionDueAtBeforeAndEscalatedAtIsNull(ApplicationStatus.RECOMMENDED, LocalDateTime.now())) {
            a.setEscalatedAt(LocalDateTime.now());
            applicationRepository.save(a);
            log.warn("APPROVAL_ESCALATED {}: {} decision was due {}", a.getApplicationNo(), a.getApprovalLevel(), a.getDecisionDueAt());
            eventPublisher.publishEvent(new ApprovalEscalated(a.getTenantId(), a.getId(), a.getApplicationNo(), a.getApprovalLevel(), a.getDecisionDueAt()));
            n++;
        }
        return n;
    }

    @Transactional(readOnly = true)
    public List<QueueItem> queue(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDateTime now = LocalDateTime.now();
        return applicationRepository.findByTenantIdAndStatusIn(tenantId, EnumSet.of(ApplicationStatus.RECOMMENDED)).stream()
                .map(a -> new QueueItem(a.getId(), a.getApplicationNo(), a.getBranchId(), a.getAmount(), a.getCurrency(), a.getApprovalLevel(), a.getRecommendedAt(),
                        a.getDecisionDueAt(), a.getDecisionDueAt() != null && now.isAfter(a.getDecisionDueAt()), a.getEscalatedAt()))
                .sorted(Comparator.comparing((QueueItem q) -> !q.overdue()).thenComparing(q -> q.dueAt() == null ? LocalDateTime.MAX : q.dueAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ApprovalBand> bands(AuthContext ctx) {
        return bandRepository.findByTenantIdOrderByFromAmount(requireTenant(ctx));
    }

    /** Replaces the matrix: bands from 0 upward without gaps or overlaps, the last one open-ended. An empty list removes it. */
    @Transactional
    public List<ApprovalBand> replace(List<BandRequest> rows, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        List<BandRequest> sorted = rows == null ? List.of() : rows.stream().sorted(Comparator.comparing(r -> r.fromAmount() == null ? BigDecimal.ZERO : r.fromAmount())).toList();
        BigDecimal expected = BigDecimal.ZERO;
        for (int i = 0; i < sorted.size(); i++) {
            BandRequest r = sorted.get(i);
            if (r.fromAmount() == null || r.level() == null || !LEVELS.contains(r.level()) || r.slaHours() == null || r.slaHours() < 1) {
                throw new AfriException("Each band needs its from amount, a level (" + String.join(", ", LEVELS) + ") and hours to decide", ResponseEnum.VALIDATION_ERROR);
            }
            if (r.fromAmount().compareTo(expected) != 0) throw new AfriException("Bands run on without gaps or overlaps: expected one from " + expected.toPlainString(), ResponseEnum.VALIDATION_ERROR);
            boolean last = i == sorted.size() - 1;
            if (last != (r.toAmount() == null)) throw new AfriException("Only the top band is open-ended", ResponseEnum.VALIDATION_ERROR);
            if (!last && r.toAmount().compareTo(r.fromAmount()) <= 0) throw new AfriException("A band ends above where it starts", ResponseEnum.VALIDATION_ERROR);
            if (!last && LEVELS.indexOf(sorted.get(i + 1).level()) < LEVELS.indexOf(r.level())) {
                throw new AfriException("A larger amount is never decided at a lower level than a smaller one", ResponseEnum.VALIDATION_ERROR);
            }
            expected = r.toAmount();
        }
        bandRepository.deleteByTenantId(tenantId);
        bandRepository.flush();
        List<ApprovalBand> out = new ArrayList<>();
        for (BandRequest r : sorted) {
            ApprovalBand b = new ApprovalBand();
            b.setTenantId(tenantId);
            b.setFromAmount(r.fromAmount());
            b.setToAmount(r.toAmount());
            b.setLevel(r.level());
            b.setSlaHours(r.slaHours());
            b.setCreatedBy(ctx.userId());
            out.add(bandRepository.save(b));
        }
        log.info("Approval matrix of {} replaced by {}: {} band(s)", tenantId, ctx.userId(), out.size());
        return out;
    }

    private boolean insider(UUID tenantId, UUID customerId) {
        LocalDate today = LocalDate.now();
        Long n = entityManager.createQuery("select count(i) from Insider i where i.tenantId = :t and i.customerId = :c and (i.fromDate is null or i.fromDate <= :d)"
                + " and (i.toDate is null or i.toDate >= :d)", Long.class).setParameter("t", tenantId).setParameter("c", customerId).setParameter("d", today).getSingleResult();
        return n != null && n > 0;
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
