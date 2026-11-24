package tz.com.microfinace.payment.services;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import tz.com.microfinace.eod.services.SubledgerSource;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** Payouts released and not yet settled, against outbound clearing (2495) at end of day. */
@Component
@RequiredArgsConstructor
public class OutboundClearingSubledger implements SubledgerSource {
    private final ApplicationContext context;

    @Override
    public String name() {
        return "outbound payments in clearing";
    }

    @Override
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        return context.getBean(PayoutService.class).inClearing(tenantId);
    }

    @Override
    public boolean debitNormal() {
        return false;
    }
}
