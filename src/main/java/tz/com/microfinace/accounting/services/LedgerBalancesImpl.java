package tz.com.microfinace.accounting.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.accounting.entities.GlAccount;
import tz.com.microfinace.accounting.entities.JournalSource;
import tz.com.microfinace.accounting.repositories.AccountTotals;
import tz.com.microfinace.accounting.repositories.GlAccountRepository;
import tz.com.microfinace.accounting.repositories.JournalLineRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static tz.com.microfinace.accounting.services.ChartServiceImpl.BEGINNING;

@Service
@RequiredArgsConstructor
public class LedgerBalancesImpl implements LedgerBalances {
    private static final LocalDate END = LocalDate.of(9999, 12, 31);

    private final GlAccountRepository accountRepository;
    private final JournalLineRepository lineRepository;

    @Override
    @Transactional(readOnly = true)
    public BigDecimal balance(UUID tenantId, String accountCode, UUID orgUnitId) {
        UUID accountId = accountRepository.findByTenantIdAndCodeIgnoreCase(tenantId, accountCode).map(GlAccount::getId).orElse(null);
        if (accountId == null) return BigDecimal.ZERO;
        return ifrs(tenantId, orgUnitId).stream()
                .filter(t -> t.accountId().equals(accountId)).map(AccountTotals::net).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal balanceIn(UUID tenantId, String accountCode, UUID orgUnitId, String currency) {
        UUID accountId = accountRepository.findByTenantIdAndCodeIgnoreCase(tenantId, accountCode).map(GlAccount::getId).orElse(null);
        if (accountId == null) return BigDecimal.ZERO;
        return ifrs(tenantId, orgUnitId).stream()
                .filter(t -> t.accountId().equals(accountId) && t.currency().equals(currency)).map(AccountTotals::currencyNet)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, BigDecimal> balanceByBranch(UUID tenantId, String accountCode, Book book) {
        UUID accountId = accountRepository.findByTenantIdAndCodeIgnoreCase(tenantId, accountCode).map(GlAccount::getId).orElse(null);
        Map<UUID, BigDecimal> out = new HashMap<>();
        if (accountId == null) return out;
        lineRepository.totals(tenantId, BEGINNING, END, EnumSet.allOf(JournalSource.class), null, Book.view(book)).stream()
                .filter(t -> t.accountId().equals(accountId)).forEach(t -> out.merge(t.orgUnitId(), t.net(), BigDecimal::add));
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean balanced(UUID tenantId) {
        return Book.views().stream().allMatch(book -> lineRepository.totals(tenantId, BEGINNING, END, EnumSet.allOf(JournalSource.class), null,
                Book.view(book)).stream().map(AccountTotals::net).reduce(BigDecimal.ZERO, BigDecimal::add).signum() == 0);
    }

    private List<AccountTotals> ifrs(UUID tenantId, UUID orgUnitId) {
        return lineRepository.totals(tenantId, BEGINNING, END, EnumSet.allOf(JournalSource.class), orgUnitId, Book.view(Book.IFRS));
    }
}
