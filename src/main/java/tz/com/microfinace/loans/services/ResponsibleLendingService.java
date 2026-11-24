package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.integration.entities.BureauEnquiry;
import tz.com.microfinace.integration.services.BureauService;
import tz.com.microfinace.loans.entities.DebtBurdenSettings;
import tz.com.microfinace.loans.entities.DebtCheck;
import tz.com.microfinace.loans.entities.LoanApplication;
import tz.com.microfinace.loans.repositories.DebtBurdenSettingsRepository;
import tz.com.microfinace.loans.repositories.DebtCheckRepository;
import tz.com.microfinace.loans.repositories.LoanApplicationRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/** Over-indebtedness limits (BR-41), the debt-burden view of an application and the client protection figures (BP-64, BP-66). */
@Service
@RequiredArgsConstructor
public class ResponsibleLendingService {
    private final DebtBurdenSettingsRepository settingsRepository;
    private final DebtCheckRepository checkRepository;
    private final LoanApplicationRepository applicationRepository;
    private final DebtBurden debtBurden;
    private final BureauService bureauService;

    public record SettingsDto(BigDecimal maxDebtServicePercent, int maxConcurrentLenders, boolean bureauRequired, int bureauMaxAgeDays,
                              Integer maxOtherLenderDpd) {
        static SettingsDto of(DebtBurdenSettings s) {
            return new SettingsDto(s.getMaxDebtServicePercent(), s.getMaxConcurrentLenders(), s.isBureauRequired(), s.getBureauMaxAgeDays(),
                    s.getMaxOtherLenderDpd());
        }
    }

    /** Over-indebtedness stops in a period: how many checks, how many stopped, and why. */
    public record Metrics(LocalDate from, LocalDate to, int checks, int stopped, BigDecimal stoppedPercent, Map<String, Integer> stopsByReason,
                          BigDecimal averageDebtServicePercent, int bureauChecks, int declaredOnly) {
    }

    @Transactional(readOnly = true)
    public SettingsDto settings(AuthContext ctx) {
        return SettingsDto.of(debtBurden.settings(requireTenant(ctx)));
    }

    @Transactional
    public SettingsDto update(SettingsDto r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r.maxDebtServicePercent() == null || r.maxDebtServicePercent().signum() <= 0 || r.maxDebtServicePercent().compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new AfriException("The debt service limit is a percentage of income above 0 and up to 100", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.maxConcurrentLenders() < 1) throw new AfriException("Allow at least one lender (this institution)", ResponseEnum.VALIDATION_ERROR);
        if (r.bureauMaxAgeDays() < 1 || r.bureauMaxAgeDays() > 90) throw new AfriException("Reuse bureau reports for 1 to 90 days", ResponseEnum.VALIDATION_ERROR);
        if (r.maxOtherLenderDpd() != null && r.maxOtherLenderDpd() < 0) throw new AfriException("Arrears days cannot be negative", ResponseEnum.VALIDATION_ERROR);
        DebtBurdenSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            DebtBurdenSettings fresh = new DebtBurdenSettings();
            fresh.setTenantId(tenantId);
            fresh.setCreatedBy(ctx.userId());
            return fresh;
        });
        s.setMaxDebtServicePercent(r.maxDebtServicePercent());
        s.setMaxConcurrentLenders(r.maxConcurrentLenders());
        s.setBureauRequired(r.bureauRequired());
        s.setBureauMaxAgeDays(r.bureauMaxAgeDays());
        s.setMaxOtherLenderDpd(r.maxOtherLenderDpd());
        s.setUpdatedBy(ctx.userId());
        return SettingsDto.of(settingsRepository.save(s));
    }

    /** What the check says now (W: "debt burden over limit: hard stop with explanation"); refresh asks the bureau if no recent report. */
    @Transactional
    public DebtBurden.Result assess(UUID applicationId, boolean refresh, AuthContext ctx) {
        LoanApplication a = applicationRepository.findById(applicationId).filter(x -> x.getTenantId().equals(requireTenant(ctx)))
                .orElseThrow(() -> new AfriException("Application not found", ResponseEnum.NOT_FOUND));
        if (a.getMonthlyIncome() == null) throw new AfriException("Record the customer's monthly income first", ResponseEnum.VALIDATION_ERROR);
        return debtBurden.assess(a, refresh, ctx.userId());
    }

    @Transactional(readOnly = true)
    public List<DebtCheck> checksOf(UUID applicationId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return checkRepository.findByApplicationIdOrderByCreatedAt(applicationId).stream().filter(c -> c.getTenantId().equals(tenantId)).toList();
    }

    @Transactional(readOnly = true)
    public List<BureauEnquiry> enquiries(UUID customerId, AuthContext ctx) {
        return bureauService.history(requireTenant(ctx), customerId);
    }

    @Transactional(readOnly = true)
    public Metrics metrics(LocalDate from, LocalDate to, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate end = to == null ? LocalDate.now() : to, start = from == null ? end.withDayOfMonth(1) : from;
        List<DebtCheck> checks = checkRepository.findByTenantIdAndCreatedAtBetween(tenantId, start.atStartOfDay(), end.plusDays(1).atStartOfDay());
        Map<String, Integer> reasons = new TreeMap<>();
        for (DebtCheck c : checks) {
            if (!c.isStopped() || c.getReasons() == null) continue;
            for (String r : c.getReasons().split("; ")) {
                String kind = r.startsWith("debt service") ? "DEBT_SERVICE_ABOVE_LIMIT" : r.contains("lenders at once") ? "TOO_MANY_LENDERS"
                        : r.startsWith("the credit bureau reports arrears") ? "ARREARS_WITH_OTHER_LENDER" : r.startsWith("a credit bureau report is required") ? "NO_BUREAU_REPORT" : "OTHER";
                reasons.merge(kind, 1, Integer::sum);
            }
        }
        int stopped = (int) checks.stream().filter(DebtCheck::isStopped).count();
        OptionalDouble avg = checks.stream().filter(c -> c.getDebtServicePercent() != null).mapToDouble(c -> c.getDebtServicePercent().doubleValue()).average();
        return new Metrics(start, end, checks.size(), stopped,
                checks.isEmpty() ? BigDecimal.ZERO : BigDecimal.valueOf(stopped * 100.0 / checks.size()).setScale(2, RoundingMode.HALF_UP), reasons,
                avg.isPresent() ? BigDecimal.valueOf(avg.getAsDouble()).setScale(2, RoundingMode.HALF_UP) : null,
                (int) checks.stream().filter(c -> "BUREAU".equals(c.getOtherDebtSource())).count(),
                (int) checks.stream().filter(c -> "DECLARED".equals(c.getOtherDebtSource())).count());
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
