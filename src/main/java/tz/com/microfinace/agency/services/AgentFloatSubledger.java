package tz.com.microfinace.agency.services;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import tz.com.microfinace.eod.services.SubledgerSource;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** Agents' e-float (2490) against the ledger at end of day. */
@Component
@RequiredArgsConstructor
public class AgentFloatSubledger implements SubledgerSource {
    private final ApplicationContext context;

    @Override
    public String name() {
        return "agent e-float";
    }

    @Override
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        return context.getBean(AgentService.class).floatByCurrency(tenantId);
    }

    @Override
    public boolean debitNormal() {
        return false;
    }
}
