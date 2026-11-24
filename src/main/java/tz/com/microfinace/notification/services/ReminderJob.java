package tz.com.microfinace.notification.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.notification.entities.NotificationEvent;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static tz.com.microfinace.notification.services.NotificationListener.money;

/**
 * Repayment reminders 3 days and 1 day before the due date, and an overdue notice at 3 days past due (BP-27 pre-due and
 * early buckets). Runs in the morning so customers are not messaged at night; each reminder goes out once.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ReminderJob {
    private final LoanPortfolio loanPortfolio;
    private final Notifier notifier;

    @Scheduled(cron = "${notification.reminders.cron:0 0 8 * * *}")
    @SchedulerLock(name = "repaymentReminders", lockAtMostFor = "PT1H")
    public void run() {
        for (UUID tenantId : loanPortfolio.tenantsWithActiveLoans()) {
            send(tenantId, LocalDate.now());
        }
    }

    /** Sends the reminders of one institution for a day; repeat calls send nothing new. Returns how many were recorded. */
    public int send(UUID tenantId, LocalDate today) {
        int sent = 0;
        for (int daysBefore : new int[]{3, 1}) {
            for (LoanPortfolio.DueInstalment d : loanPortfolio.unpaidDueOn(tenantId, today.plusDays(daysBefore))) {
                sent += notify(tenantId, d, NotificationEvent.REPAYMENT_DUE, "REPAYMENT_DUE:" + d.loanId() + ":" + d.dueDate() + ":" + daysBefore, null);
            }
        }
        for (LoanPortfolio.DueInstalment d : loanPortfolio.unpaidDueOn(tenantId, today.minusDays(3))) {
            sent += notify(tenantId, d, NotificationEvent.LOAN_OVERDUE, "LOAN_OVERDUE:" + d.loanId() + ":" + d.dueDate(), "3");
        }
        log.info("{} repayment reminder(s) recorded for tenant {}", sent, tenantId);
        return sent;
    }

    private int notify(UUID tenantId, LoanPortfolio.DueInstalment d, NotificationEvent event, String key, String daysOverdue) {
        Map<String, String> v = new HashMap<>();
        v.put("loanNo", d.loanNo());
        v.put("dueDate", d.dueDate().toString());
        v.put("amountDue", money(d.amountDue()));
        v.put("currency", d.currency());
        if (daysOverdue != null) v.put("daysOverdue", daysOverdue);
        return notifier.notify(tenantId, d.customerId(), event, key, v).isPresent() ? 1 : 0;
    }
}
