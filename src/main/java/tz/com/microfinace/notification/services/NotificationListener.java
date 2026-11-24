package tz.com.microfinace.notification.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tz.com.microfinace.loans.services.LoanEvent;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsEvent;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Turns savings and loan events into customer SMS, after the business transaction has committed. */
@Component
@RequiredArgsConstructor
public class NotificationListener {
    private final Notifier notifier;
    private final SavingsDirectory savingsDirectory;
    private final LoanPortfolio loanPortfolio;

    @TransactionalEventListener
    public void onSavings(SavingsEvent e) {
        NotificationEvent event = switch (e.type()) {
            case SAVINGS_ACCOUNT_OPENED -> NotificationEvent.SAVINGS_ACCOUNT_OPENED;
            case SAVINGS_DEPOSITED -> NotificationEvent.SAVINGS_DEPOSITED;
            case SAVINGS_WITHDRAWN -> NotificationEvent.SAVINGS_WITHDRAWN;
            case ACCOUNT_DORMANT -> NotificationEvent.ACCOUNT_DORMANT;
            default -> null;
        };
        if (event == null) return;
        Map<String, String> v = new HashMap<>();
        v.put("accountNo", e.accountNo());
        v.put("amount", money(e.amount()));
        savingsDirectory.balance(e.tenantId(), e.accountId()).ifPresent(b -> {
            v.put("balance", money(b.balance()));
            v.put("currency", b.currency());
        });
        notifier.notify(e.tenantId(), e.customerId(), event, event + ":" + e.accountId() + ":" + UUID.randomUUID(), v);
    }

    @TransactionalEventListener
    public void onLoan(LoanEvent e) {
        NotificationEvent event = switch (e.type()) {
            case LOAN_APPROVED -> NotificationEvent.LOAN_APPROVED;
            case LOAN_DISBURSED -> NotificationEvent.LOAN_DISBURSED;
            case REPAYMENT_POSTED -> NotificationEvent.REPAYMENT_POSTED;
            case LOAN_CLOSED -> NotificationEvent.LOAN_CLOSED;
            default -> null;
        };
        if (event == null) return;
        Map<String, String> v = new HashMap<>();
        v.put("amount", money(e.amount()));
        v.put(event == NotificationEvent.LOAN_APPROVED ? "applicationNo" : "loanNo", e.reference());
        String key = event + ":" + e.id();
        if (event != NotificationEvent.LOAN_APPROVED) {
            loanPortfolio.summary(e.tenantId(), e.id()).ifPresent(s -> {
                v.put("currency", s.currency());
                v.put("outstanding", money(s.outstanding()));
                v.put("nextDueDate", date(s.nextDueDate()));
                v.put("nextDueAmount", money(s.nextDueAmount()));
            });
        }
        // approval, disbursement and closure happen once per loan; each repayment is its own message
        notifier.notify(e.tenantId(), e.customerId(), event, event == NotificationEvent.REPAYMENT_POSTED ? key + ":" + UUID.randomUUID() : key, v);
    }

    static String money(BigDecimal amount) {
        if (amount == null) return "";
        DecimalFormat f = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.ENGLISH));
        return f.format(amount);
    }

    static String date(LocalDate d) {
        return d == null ? "" : d.toString();
    }
}
