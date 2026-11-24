package tz.com.microfinace.compliance.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.compliance.entities.*;
import tz.com.microfinace.compliance.repositories.AmlAlertRepository;
import tz.com.microfinace.compliance.repositories.AmlEventRepository;
import tz.com.microfinace.compliance.repositories.AmlSettingsRepository;
import tz.com.microfinace.compliance.repositories.MonitoredCustomerRepository;
import tz.com.microfinace.fxReference.services.FxRates;
import tz.com.microfinace.kyc.services.CustomerRiskDirectory;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Scores each transaction as it happens (BP-61 steps 1-4). Runs in its own transaction, so an alert stays recorded
 * when the payment it refuses is rolled back.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AmlMonitorService implements TransactionMonitor {
    private final AmlSettingsRepository settingsRepository;
    private final AmlEventRepository eventRepository;
    private final AmlAlertRepository alertRepository;
    private final MonitoredCustomerRepository monitoredRepository;
    private final CustomerRiskDirectory riskDirectory;
    private final FxRates fxRates;
    private final TenantService tenantService;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Decision check(Check c) {
        long started = System.nanoTime();
        // the same transaction asked again (a retry, or a held payment tried again): the same answer
        Optional<AmlAlert> earlier = alertRepository.findFirstByTenantIdAndTransactionRefOrderByCreatedAtDesc(c.tenantId(), c.reference());
        if (earlier.isPresent()) {
            AmlAlert a = earlier.get();
            AmlOutcome outcome = switch (a.getHoldState()) {
                case HELD -> AmlOutcome.HOLD;
                case BLOCKED -> AmlOutcome.BLOCK;
                case RELEASED -> AmlOutcome.ALLOW;
                case NONE -> a.getOutcome();
            };
            return new Decision(outcome, a.getId(), a.getScore(), codes(a));
        }
        if (!eventRepository.findByTenantIdAndReference(c.tenantId(), c.reference()).isEmpty()) {
            return new Decision(AmlOutcome.ALLOW, null, 0, List.of());
        }
        AmlSettings s = settingsRepository.findByTenantId(c.tenantId()).orElseGet(AmlSettings::new);
        LocalDateTime now = LocalDateTime.now();
        String base = baseCurrency(c);
        BigDecimal amountBase = c.currency() == null || c.currency().equals(base) ? c.amount()
                : c.amount().multiply(fxRates.mid(now.toLocalDate(), c.currency(), base), MathContext.DECIMAL64);
        amountBase = amountBase.setScale(2, RoundingMode.HALF_UP);
        List<AmlEvent> history = eventRepository.findByTenantIdAndCustomerIdAndOccurredAtAfter(c.tenantId(), c.customerId(), now.minusDays(7)).stream()
                .filter(e -> e.getOutcome() != AmlOutcome.BLOCK).toList();
        AmlRules.Result r = AmlRules.evaluate(new AmlRules.Input(c, amountBase, history, now, s, riskDirectory.risk(c.tenantId(), c.customerId()),
                monitoredRepository.existsByTenantIdAndCustomerIdAndUntilGreaterThanEqual(c.tenantId(), c.customerId(), now.toLocalDate()),
                c.outbound() ? riskDirectory.screenName(c.tenantId(), c.counterpartyName()) : List.of()));

        AmlEvent e = new AmlEvent();
        e.setTenantId(c.tenantId());
        e.setCustomerId(c.customerId());
        e.setReference(c.reference());
        e.setType(c.type());
        e.setOutbound(c.outbound());
        e.setChannel(c.channel());
        e.setAmount(c.amount());
        e.setCurrency(c.currency() == null ? base : c.currency());
        e.setAmountBase(amountBase);
        e.setOccurredAt(now);
        e.setScore(r.score());
        e.setOutcome(r.outcome());
        e.setRuleVersion(s.getRuleVersion());
        eventRepository.save(e);
        if (r.outcome() == AmlOutcome.ALLOW) return new Decision(AmlOutcome.ALLOW, null, r.score(), r.scenarios());

        AmlAlert a = new AmlAlert();
        a.setTenantId(c.tenantId());
        a.setAlertNo(DocumentNumbers.next("AML", no -> alertRepository.existsByTenantIdAndAlertNo(c.tenantId(), no)));
        a.setTransactionRef(c.reference());
        a.setTransactionType(c.type());
        a.setCustomerId(c.customerId());
        a.setAccountRef(c.accountRef());
        a.setOutbound(c.outbound());
        a.setChannel(c.channel());
        a.setAmount(c.amount());
        a.setCurrency(e.getCurrency());
        a.setAmountBase(amountBase);
        a.setCounterpartyName(c.counterpartyName());
        a.setScore(r.score());
        a.setScenarioCodes(String.join(",", r.scenarios()));
        a.setEvidence(truncate(String.join("; ", r.evidence())));
        a.setOutcome(r.outcome());
        a.setHoldState(r.outcome() == AmlOutcome.HOLD ? HoldState.HELD : r.outcome() == AmlOutcome.BLOCK ? HoldState.BLOCKED : HoldState.NONE);
        if (r.outcome() == AmlOutcome.HOLD) a.setDueAt(now.plusMinutes(s.getHoldSlaMinutes()));
        a.setRuleVersion(s.getRuleVersion());
        a.setCreatedBy(c.actorId());
        alertRepository.save(a);
        log.warn("AML alert {} ({} {}): score {} {} -> {} in {} ms", a.getAlertNo(), c.type(), c.reference(), r.score(), r.scenarios(), r.outcome(),
                (System.nanoTime() - started) / 1_000_000);
        return new Decision(r.outcome(), a.getId(), r.score(), r.scenarios());
    }

    private String baseCurrency(Check c) {
        String base = tenantService.getSettings(c.tenantId()).getBaseCurrency();
        return base != null ? base : c.currency();
    }

    private static List<String> codes(AmlAlert a) {
        return a.getScenarioCodes().isBlank() ? List.of() : Arrays.asList(a.getScenarioCodes().split(","));
    }

    private static String truncate(String s) {
        return s.length() > 2000 ? s.substring(0, 1997) + "..." : s;
    }
}
