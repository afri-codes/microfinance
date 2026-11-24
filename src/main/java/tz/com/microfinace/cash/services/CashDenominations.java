package tz.com.microfinace.cash.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.entities.CashDenomination;
import tz.com.microfinace.cash.entities.CountLine;
import tz.com.microfinace.cash.repositories.CashDenominationRepository;

import java.math.BigDecimal;
import java.util.*;

/**
 * The notes and coins a count may use (BP-33 steps 1, 4 and 8): the institution's list for the currency, else the
 * built-in list of the issuing central bank. A currency with neither is not checked.
 */
@Service
@RequiredArgsConstructor
public class CashDenominations {
    /** Bank of Tanzania notes and coins in circulation; US and euro notes (coins are not taken by tellers). */
    private static final Map<String, List<String>> BUILT_IN = Map.of(
            "TZS", List.of("10000", "5000", "2000", "1000", "500", "200", "100", "50"),
            "USD", List.of("100", "50", "20", "10", "5", "2", "1"),
            "EUR", List.of("500", "200", "100", "50", "20", "10", "5"),
            "KES", List.of("1000", "500", "200", "100", "50", "20", "10", "5", "1"));

    private final CashDenominationRepository repository;

    public record Denominations(String currency, boolean custom, List<BigDecimal> values) {
    }

    @Transactional(readOnly = true)
    public Denominations of(UUID tenantId, String currency) {
        List<CashDenomination> own = repository.findByTenantIdAndCurrencyOrderByValueDesc(tenantId, currency);
        if (!own.isEmpty()) return new Denominations(currency, true, own.stream().map(d -> d.getValue().stripTrailingZeros()).toList());
        return new Denominations(currency, false, BUILT_IN.getOrDefault(currency, List.of()).stream().map(BigDecimal::new).toList());
    }

    @Transactional
    public Denominations set(String currency, List<BigDecimal> values, AuthContext ctx) {
        UUID tenantId = ctx.tenantId();
        if (tenantId == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        String ccy = currency == null ? "" : currency.trim().toUpperCase(Locale.ROOT);
        if (ccy.length() != 3) throw new AfriException("Give the currency code", ResponseEnum.VALIDATION_ERROR);
        Set<BigDecimal> unique = new TreeSet<>(Comparator.reverseOrder());
        for (BigDecimal v : values == null ? List.<BigDecimal>of() : values) {
            if (v == null || v.signum() <= 0) throw new AfriException("Denominations are positive amounts", ResponseEnum.VALIDATION_ERROR);
            unique.add(v.stripTrailingZeros());
        }
        repository.deleteByTenantIdAndCurrency(tenantId, ccy);
        repository.flush();
        for (BigDecimal v : unique) { // an empty list goes back to the built-in one
            CashDenomination d = new CashDenomination();
            d.setTenantId(tenantId);
            d.setCurrency(ccy);
            d.setValue(v);
            d.setCreatedBy(ctx.userId());
            repository.save(d);
        }
        return of(tenantId, ccy);
    }

    /** Refuses a count line in a note or coin that does not exist in the currency. */
    public void check(UUID tenantId, String currency, List<CountLine> lines) {
        Denominations d = of(tenantId, currency);
        if (d.values().isEmpty() || lines == null) return;
        for (CountLine l : lines) {
            if (l.getDenomination() == null) continue;
            if (d.values().stream().noneMatch(v -> v.compareTo(l.getDenomination()) == 0)) {
                throw new AfriException(l.getDenomination().stripTrailingZeros().toPlainString() + " is not a " + currency + " note or coin ("
                        + String.join(", ", d.values().stream().map(BigDecimal::toPlainString).toList()) + ")", ResponseEnum.VALIDATION_ERROR);
            }
        }
    }
}
