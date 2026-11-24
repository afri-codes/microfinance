package tz.com.microfinace.groups.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.groups.repositories.GroupFundEntryRepository;
import tz.com.microfinace.loans.services.LoanBook;

import java.math.BigDecimal;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Group and social funds held for groups (2470) against the ledger at end of day; and the meeting clearing account
 * (2480), which every posted meeting leaves at zero.
 */
@Component
@RequiredArgsConstructor
public class GroupFundSubledger implements SubledgerSource {
    private final GroupFundEntryRepository fundRepository;

    @Override
    public String name() {
        return "group funds";
    }

    @Override
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (Object[] row : fundRepository.totalsByCurrency(tenantId)) {
            out.put(MeetingService.GROUP_FUNDS + "|" + row[0], (BigDecimal) row[1]);
            out.put(LoanBook.GROUP_MEETING_CLEARING + "|" + row[0], BigDecimal.ZERO);
        }
        return out;
    }

    @Override
    public boolean debitNormal() {
        return false;
    }
}
