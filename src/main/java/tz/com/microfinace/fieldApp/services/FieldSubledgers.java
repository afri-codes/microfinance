package tz.com.microfinace.fieldApp.services;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.fieldApp.repositories.FieldCashEntryRepository;
import tz.com.microfinace.loans.services.LoanBook;

import java.math.BigDecimal;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** End-of-day reconciliation (BP-34 step 10) of the cash officers hold (1160) and of disputed field collections (2415). */
@Configuration
@RequiredArgsConstructor
public class FieldSubledgers {
    private final FieldCashEntryRepository cashRepository;

    @Bean
    SubledgerSource fieldCashSubledger() {
        return new SubledgerSource() {
            public String name() {
                return "cash with field officers";
            }

            public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
                Map<String, BigDecimal> out = new TreeMap<>();
                for (Object[] row : cashRepository.totalsByCurrency(tenantId)) out.put(LoanBook.FIELD_CASH + "|" + row[0], (BigDecimal) row[1]);
                return out;
            }

            public boolean debitNormal() {
                return true;
            }
        };
    }

    @Bean
    SubledgerSource disputedCollectionsSubledger(org.springframework.context.ApplicationContext context) {
        return new SubledgerSource() {
            public String name() {
                return "disputed field collections";
            }

            public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
                Map<String, BigDecimal> out = context.getBean(SyncService.class).disputedByCurrency(tenantId);
                if (out.isEmpty()) cashRepository.totalsByCurrency(tenantId).forEach(row -> out.put(SyncService.DISPUTED + "|" + row[0], BigDecimal.ZERO));
                return out;
            }

            public boolean debitNormal() {
                return false;
            }
        };
    }
}
