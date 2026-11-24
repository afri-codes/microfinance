package tz.com.microfinace.modelGovernance.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tz.com.microfinace.modelGovernance.entities.GovernedModel;
import tz.com.microfinace.modelGovernance.repositories.GovernedModelRepository;

import java.time.LocalDate;

/** Every night: each active model's deployed versions measured against their thresholds (BP-62 step 6), one model at a time. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ModelMonitorJob {
    private final GovernedModelRepository modelRepository;
    private final ModelGovernanceService governance;

    @Scheduled(cron = "${model-governance.monitor-cron:0 15 2 * * *}")
    @SchedulerLock(name = "modelMonitor", lockAtMostFor = "PT1H")
    public void run() {
        LocalDate today = LocalDate.now();
        int measured = 0;
        for (GovernedModel m : modelRepository.findByStatus(GovernedModel.Status.ACTIVE)) {
            try {
                measured += governance.monitor(m.getTenantId(), m.getId(), today, false, null).size();
            } catch (RuntimeException e) {
                log.error("Monitoring model {} of tenant {} failed", m.getCode(), m.getTenantId(), e);
            }
        }
        log.info("Model monitoring {}: {} version(s) measured", today, measured);
    }
}
