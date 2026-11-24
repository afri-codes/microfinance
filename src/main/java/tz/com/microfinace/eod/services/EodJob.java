package tz.com.microfinace.eod.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tz.com.microfinace.eod.entities.BusinessDay;
import tz.com.microfinace.eod.entities.EodRun;
import tz.com.microfinace.eod.entities.EodRunStatus;
import tz.com.microfinace.eod.repositories.BusinessDayRepository;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.savings.services.SavingsDirectory;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Closes every institution's business days up to yesterday, once across all instances. An institution stops at the
 * first day that is blocked or fails; staff fix the cause and the next night (or a manual run) resumes it.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class EodJob {
    private final EodService eodService;
    private final BusinessDayRepository businessDayRepository;
    private final LoanPortfolio loanPortfolio;
    private final SavingsDirectory savingsDirectory;

    @Scheduled(cron = "${eod.cron:0 0 2 * * *}")
    @SchedulerLock(name = "endOfDay", lockAtMostFor = "PT4H")
    public void run() {
        Set<UUID> tenants = new LinkedHashSet<>(loanPortfolio.tenantsWithActiveLoans());
        tenants.addAll(savingsDirectory.tenantsWithOpenAccounts());
        LocalDate yesterday = LocalDate.now().minusDays(1);
        for (UUID tenantId : tenants) {
            LocalDate last = businessDayRepository.findByTenantId(tenantId).map(BusinessDay::getLastClosedDate).orElse(null);
            for (LocalDate day = last == null ? yesterday : last.plusDays(1); !day.isAfter(yesterday); day = day.plusDays(1)) {
                try {
                    EodRun run = eodService.runDay(tenantId, day, null);
                    if (run.getStatus() != EodRunStatus.COMPLETED) break;
                } catch (RuntimeException e) {
                    log.error("End-of-day {} failed for tenant {}: {}", day, tenantId, e.getMessage());
                    break;
                }
            }
        }
    }
}
