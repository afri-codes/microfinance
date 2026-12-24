package tz.com.microfinace.integration.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.integration.entities.BureauSubmission;
import tz.com.microfinace.integration.repositories.BureauSubmissionRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Reporting our loans to the credit bureau (BP-26 "credit bureau updated", BP-27 negative listing). Each month every
 * loan that was running at the month's end, written off, or closed during the month is sent with its borrower's
 * identity, balances, arrears and status, so other lenders see repaid loans (positive data) as well as arrears and
 * write-offs. Runs on the 2nd for the month before; a month can be sent again (the bureau replaces it).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BureauReporting {
    private final CreditBureau bureau;
    private final BureauSubmissionRepository submissionRepository;
    private final CustomerService customerService;
    @PersistenceContext
    private EntityManager entityManager;

    @Scheduled(cron = "${integration.bureau.submission-cron:0 0 5 2 * *}")
    @SchedulerLock(name = "bureauSubmission", lockAtMostFor = "PT2H")
    public void monthly() {
        if (!bureau.configured()) return;
        String period = YearMonth.now().minusMonths(1).toString();
        for (UUID tenantId : entityManager.createQuery("select t.id from Tenant t where t.status = tz.com.microfinace.tenant.entities.TenantStatus.ACTIVE", UUID.class).getResultList()) {
            if (submissionRepository.existsByTenantIdAndPeriodAndStatus(tenantId, period, BureauSubmission.Status.SENT)) continue;
            try {
                submit(tenantId, period, null);
            } catch (Exception e) {
                log.error("BUREAU_SUBMISSION {} of {} failed: {}", period, tenantId, e.getMessage());
            }
        }
    }

    @Transactional
    public BureauSubmission run(String period, AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        YearMonth m;
        try {
            m = YearMonth.parse(period);
        } catch (Exception e) {
            throw new AfriException("Give the month as yyyy-MM", ResponseEnum.VALIDATION_ERROR);
        }
        if (!m.isBefore(YearMonth.now())) throw new AfriException("A month is reported once it has ended", ResponseEnum.VALIDATION_ERROR);
        return submit(ctx.tenantId(), m.toString(), ctx.userId());
    }

    @Transactional
    public BureauSubmission submit(UUID tenantId, String period, UUID actorId) {
        List<CreditBureau.CreditRecord> records = records(tenantId, YearMonth.parse(period));
        BureauSubmission s = new BureauSubmission();
        s.setTenantId(tenantId);
        s.setPeriod(period);
        s.setProvider(bureau.provider());
        s.setRecords(records.size());
        s.setCreatedBy(actorId);
        if (!bureau.configured()) {
            s.setStatus(BureauSubmission.Status.NOT_CONFIGURED);
            s.setError("no credit bureau is configured (integration.bureau.url)");
            return submissionRepository.save(s);
        }
        try {
            CreditBureau.Submission r = bureau.submit(tenantId, period, records);
            s.setStatus(BureauSubmission.Status.SENT);
            s.setReference(r.reference());
            s.setAccepted(r.accepted());
            s.setRejected(r.rejected().isEmpty() ? null : r.rejected().stream().map(x -> x.accountNo() + ": " + x.reason()).collect(Collectors.joining("\n")));
            log.info("BUREAU_SUBMISSION {} of {}: {} sent, {} accepted, {} rejected", period, tenantId, records.size(), r.accepted(), r.rejected().size());
        } catch (RuntimeException e) {
            s.setStatus(BureauSubmission.Status.FAILED);
            s.setError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().substring(0, Math.min(500, e.getMessage().length())));
        }
        return submissionRepository.save(s);
    }

    @Transactional(readOnly = true)
    public List<BureauSubmission> submissions(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return submissionRepository.findTop60ByTenantIdOrderByCreatedAtDesc(ctx.tenantId());
    }

    /** Running at the month's end, written off, or closed during the month; balances and arrears from the schedule as at the month's end. */
    List<CreditBureau.CreditRecord> records(UUID tenantId, YearMonth month) {
        LocalDate start = month.atDay(1), end = month.atEndOfMonth();
        List<Object[]> loans = entityManager.createQuery("select l.id, l.loanNo, l.customerId, l.currency, l.principal, l.disbursedOn, l.maturityDate, l.closedOn, l.status, l.dpd"
                + " from Loan l where l.tenantId = :t and l.disbursedOn <= :end and (l.status in (tz.com.microfinace.loans.entities.LoanStatus.ACTIVE,"
                + " tz.com.microfinace.loans.entities.LoanStatus.WRITTEN_OFF) or (l.closedOn >= :start and l.closedOn <= :end))", Object[].class)
                .setParameter("t", tenantId).setParameter("start", start).setParameter("end", end).getResultList();
        if (loans.isEmpty()) return List.of();
        Map<UUID, Object[]> balances = new HashMap<>();
        for (Object[] b : entityManager.createQuery("select i.loanId, sum(i.principalDue - i.principalPaid + i.interestDue - i.interestPaid + i.feeDue - i.feePaid + i.penaltyDue - i.penaltyPaid),"
                        + " sum(case when i.dueDate <= :end then i.principalDue - i.principalPaid + i.interestDue - i.interestPaid + i.feeDue - i.feePaid + i.penaltyDue - i.penaltyPaid else 0 end),"
                        + " max(i.principalDue + i.interestDue + i.feeDue) from LoanInstalment i where i.loanId in :ids group by i.loanId", Object[].class)
                .setParameter("end", end).setParameter("ids", loans.stream().map(l -> (UUID) l[0]).toList()).getResultList()) {
            balances.put((UUID) b[0], b);
        }
        Map<UUID, CustomerKycView> customers = new HashMap<>();
        List<CreditBureau.CreditRecord> out = new ArrayList<>();
        for (Object[] l : loans) {
            CustomerKycView c = customers.computeIfAbsent((UUID) l[2], id -> customerService.getForKyc(tenantId, id));
            Object[] b = balances.get((UUID) l[0]);
            String status = String.valueOf(l[8]);
            boolean closed = l[7] != null && !((LocalDate) l[7]).isAfter(end) && "CLOSED".equals(status);
            BigDecimal outstanding = closed || b == null ? BigDecimal.ZERO : ((BigDecimal) b[1]).max(BigDecimal.ZERO);
            BigDecimal overdue = closed || b == null ? BigDecimal.ZERO : ((BigDecimal) b[2]).max(BigDecimal.ZERO);
            out.add(new CreditBureau.CreditRecord(new CreditBureau.Subject(c.idType() == null ? null : c.idType().name(), c.idNumber(), c.displayName(), c.dateOfBirth(), c.phone()),
                    c.customerNo(), (String) l[1], "INSTALMENT_LOAN", closed ? "CLOSED" : "WRITTEN_OFF".equals(status) ? "WRITTEN_OFF" : "OPEN", (String) l[3], (LocalDate) l[5],
                    (LocalDate) l[6], closed ? (LocalDate) l[7] : null, (BigDecimal) l[4], outstanding, overdue, b == null ? BigDecimal.ZERO : (BigDecimal) b[3],
                    closed ? 0 : (Integer) l[9]));
        }
        return out;
    }
}
