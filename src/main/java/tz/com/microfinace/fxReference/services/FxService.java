package tz.com.microfinace.fxReference.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fxReference.entities.*;
import tz.com.microfinace.fxReference.repositories.FxQuoteRepository;
import tz.com.microfinace.fxReference.repositories.FxRateRepository;
import tz.com.microfinace.fxReference.repositories.FxSettingsRepository;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * FX rates (BP-53 steps 1-3, FR-FIN-09). Each source submits the day's rate; when at least two sources agree within the
 * tolerance the average is published at once, otherwise (sources differ, one source only, a large move from the last
 * rate, or a manual rate) it waits for a second person in treasury to approve it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FxService implements FxRates {
    private static final MathContext MC = MathContext.DECIMAL64;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    /** Pairs are crossed through these when there is no direct rate. */
    private static final List<String> PIVOTS = List.of("USD", "EUR");

    private final FxQuoteRepository quoteRepository;
    private final FxRateRepository rateRepository;
    private final FxSettingsRepository settingsRepository;

    @Value("${fx.tolerance-percent:1}")
    private BigDecimal tolerancePercent;
    @Value("${fx.day-move-percent:5}")
    private BigDecimal dayMovePercent;
    @Value("${fx.max-age-days:5}")
    private int maxAgeDays;

    public record QuoteRequest(LocalDate date, String currency, String quoteCurrency, RateSource source, BigDecimal rate) {
    }

    // ---------------------------------------------------------------- rates in

    @Transactional
    public FxRate submit(QuoteRequest r, AuthContext ctx) {
        LocalDate date = r.date() == null ? LocalDate.now() : r.date();
        String ccy = code(r.currency()), quote = code(r.quoteCurrency());
        if (ccy.equals(quote)) throw new AfriException("A rate needs two different currencies", ResponseEnum.VALIDATION_ERROR);
        if (r.rate() == null || r.rate().signum() <= 0) throw new AfriException("The rate must be positive", ResponseEnum.VALIDATION_ERROR);
        if (r.source() == null) throw new AfriException("Give the source", ResponseEnum.VALIDATION_ERROR);
        FxQuote q = new FxQuote();
        q.setRateDate(date);
        q.setCurrency(ccy);
        q.setQuoteCurrency(quote);
        q.setSource(r.source());
        q.setRate(r.rate());
        q.setCreatedBy(ctx.userId());
        quoteRepository.save(q);
        return decide(date, ccy, quote, r.source() == RateSource.MANUAL ? r.rate() : null, ctx.userId());
    }

    /** Publishes, or proposes for approval, the day's rate of a pair from its quotes. */
    FxRate decide(LocalDate date, String ccy, String quote, BigDecimal manual, UUID actorId) {
        List<FxQuote> quotes = quoteRepository.findByRateDateAndCurrencyAndQuoteCurrency(date, ccy, quote).stream()
                .filter(x -> x.getSource() != RateSource.MANUAL).toList();
        // the latest quote of each automatic source counts
        Map<RateSource, BigDecimal> bySource = new EnumMap<>(RateSource.class);
        quotes.stream().sorted(Comparator.comparing(FxQuote::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder())))
                .forEach(x -> bySource.put(x.getSource(), x.getRate()));
        BigDecimal rate;
        List<String> concerns = new ArrayList<>();
        String basis;
        if (manual != null) {
            rate = manual;
            basis = "manual rate";
            concerns.add("manual rates are approved by a second person");
        } else {
            BigDecimal min = Collections.min(bySource.values()), max = Collections.max(bySource.values());
            rate = bySource.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal.valueOf(bySource.size()), MC);
            basis = "average of " + bySource.keySet();
            if (bySource.size() < 2) concerns.add("one source only");
            BigDecimal differ = max.subtract(min).multiply(HUNDRED).divide(rate, MC);
            if (differ.compareTo(tolerancePercent) > 0) concerns.add("sources differ by " + differ.setScale(2, RoundingMode.HALF_UP) + "%");
        }
        rateRepository.findFirstByCurrencyAndQuoteCurrencyAndStatusAndRateDateLessThanEqualOrderByRateDateDescCreatedAtDesc(ccy, quote,
                RateStatus.PUBLISHED, date.minusDays(1)).ifPresent(prev -> {
            BigDecimal move = rate.subtract(prev.getRate()).abs().multiply(HUNDRED).divide(prev.getRate(), MC);
            if (move.compareTo(dayMovePercent) > 0) {
                concerns.add("moved " + move.setScale(2, RoundingMode.HALF_UP) + "% from " + prev.getRateDate());
            }
        });
        // the new proposal replaces the day's earlier ones
        rateRepository.findByRateDateAndCurrencyAndQuoteCurrencyAndStatusIn(date, ccy, quote, List.of(RateStatus.PUBLISHED, RateStatus.PENDING_APPROVAL))
                .forEach(old -> {
                    old.setStatus(RateStatus.SUPERSEDED);
                    rateRepository.save(old);
                });
        FxRate f = new FxRate();
        f.setRateDate(date);
        f.setCurrency(ccy);
        f.setQuoteCurrency(quote);
        f.setRate(rate.setScale(8, RoundingMode.HALF_UP));
        f.setStatus(concerns.isEmpty() ? RateStatus.PUBLISHED : RateStatus.PENDING_APPROVAL);
        f.setBasis(basis + (concerns.isEmpty() ? "" : "; needs approval: " + String.join(", ", concerns)));
        f.setSubmittedBy(actorId);
        f.setCreatedBy(actorId);
        f = rateRepository.save(f);
        if (f.getStatus() == RateStatus.PUBLISHED) log.info("FX_RATE_PUBLISHED {} {}/{} = {}", date, ccy, quote, f.getRate());
        return f;
    }

    /** Treasury's second person approves (or rejects) a pending rate. */
    @Transactional
    public FxRate decide(UUID rateId, boolean approve, AuthContext ctx) {
        FxRate f = rateRepository.findById(rateId).orElseThrow(() -> new AfriException("Rate not found", ResponseEnum.NOT_FOUND));
        if (f.getStatus() != RateStatus.PENDING_APPROVAL) throw new AfriException("The rate is " + f.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(f.getSubmittedBy(), ctx.userId());
        f.setStatus(approve ? RateStatus.PUBLISHED : RateStatus.REJECTED);
        f.setApprovedBy(ctx.userId());
        f.setApprovedAt(LocalDateTime.now());
        if (approve) log.info("FX_RATE_PUBLISHED {} {}/{} = {} (approved)", f.getRateDate(), f.getCurrency(), f.getQuoteCurrency(), f.getRate());
        return rateRepository.save(f);
    }

    @Transactional(readOnly = true)
    public List<FxRate> rates(LocalDate date) {
        return rateRepository.findByRateDateOrderByCurrencyAscQuoteCurrencyAsc(date == null ? LocalDate.now() : date);
    }

    @Transactional(readOnly = true)
    public List<FxRate> pending() {
        return rateRepository.findByStatusOrderByRateDateDesc(RateStatus.PENDING_APPROVAL);
    }

    // ---------------------------------------------------------------- rates out

    @Override
    @Transactional(readOnly = true, noRollbackFor = AfriException.class) // no rate is the caller's to handle, not a reason to undo its work
    public BigDecimal mid(LocalDate date, String from, String to) {
        String a = code(from), b = code(to);
        if (a.equals(b)) return BigDecimal.ONE;
        BigDecimal direct = pair(date, a, b);
        if (direct != null) return direct;
        for (String pivot : PIVOTS) {
            if (pivot.equals(a) || pivot.equals(b)) continue;
            BigDecimal x = pair(date, a, pivot), y = pair(date, pivot, b);
            if (x != null && y != null) return x.multiply(y, MC);
        }
        throw new AfriException("No published " + a + "/" + b + " rate within " + maxAgeDays + " days of " + date, ResponseEnum.VALIDATION_ERROR);
    }

    @Override
    @Transactional(readOnly = true)
    public Conversion convert(UUID tenantId, LocalDate date, BigDecimal amount, String from, String to) {
        BigDecimal mid = mid(date, from, to);
        BigDecimal spread = settings(tenantId).getSpreadPercent().divide(HUNDRED, MC);
        // the institution buys "from" from the customer: it pays a little less than mid
        BigDecimal rate = mid.multiply(BigDecimal.ONE.subtract(spread), MC);
        int scale = scale(to);
        BigDecimal converted = amount.multiply(rate, MC).setScale(scale, RoundingMode.DOWN);
        BigDecimal atMid = amount.multiply(mid, MC).setScale(scale, RoundingMode.HALF_UP);
        return new Conversion(amount, code(from), converted, code(to), rate.setScale(8, RoundingMode.HALF_UP), mid.setScale(8, RoundingMode.HALF_UP),
                atMid.subtract(converted));
    }

    @Override
    @Transactional(readOnly = true)
    public Conversion costOf(UUID tenantId, LocalDate date, BigDecimal amount, String currency, String payIn) {
        BigDecimal mid = mid(date, currency, payIn);
        BigDecimal spread = settings(tenantId).getSpreadPercent().divide(HUNDRED, MC);
        // the institution sells "currency" to the customer: it charges a little more than mid
        BigDecimal rate = mid.multiply(BigDecimal.ONE.add(spread), MC);
        int scale = scale(payIn);
        BigDecimal cost = amount.multiply(rate, MC).setScale(scale, RoundingMode.UP);
        BigDecimal atMid = amount.multiply(mid, MC).setScale(scale, RoundingMode.HALF_UP);
        return new Conversion(amount, code(currency), cost, code(payIn), rate.setScale(8, RoundingMode.HALF_UP), mid.setScale(8, RoundingMode.HALF_UP),
                cost.subtract(atMid));
    }

    /** 1 a = ? b from a published rate no older than the maximum age, directly or inverted. */
    private BigDecimal pair(LocalDate date, String a, String b) {
        LocalDate oldest = date.minusDays(maxAgeDays);
        Optional<FxRate> direct = rateRepository.findFirstByCurrencyAndQuoteCurrencyAndStatusAndRateDateLessThanEqualOrderByRateDateDescCreatedAtDesc(
                a, b, RateStatus.PUBLISHED, date).filter(r -> !r.getRateDate().isBefore(oldest));
        if (direct.isPresent()) return direct.get().getRate();
        return rateRepository.findFirstByCurrencyAndQuoteCurrencyAndStatusAndRateDateLessThanEqualOrderByRateDateDescCreatedAtDesc(
                        b, a, RateStatus.PUBLISHED, date).filter(r -> !r.getRateDate().isBefore(oldest))
                .map(r -> BigDecimal.ONE.divide(r.getRate(), MC)).orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public RevaluationAccounts revaluationAccounts(UUID tenantId) {
        FxSettings s = settings(tenantId);
        return new RevaluationAccounts(s.getGainAccount(), s.getLossAccount());
    }

    // ---------------------------------------------------------------- the institution's FX settings

    @Transactional(readOnly = true)
    public FxSettings settings(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            FxSettings s = new FxSettings();
            s.setTenantId(tenantId);
            return s;
        });
    }

    @Transactional
    public FxSettings updateSettings(BigDecimal spreadPercent, String gainAccount, String lossAccount, AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Institution staff only", ResponseEnum.FORBIDDEN);
        if (spreadPercent == null || spreadPercent.signum() < 0 || spreadPercent.compareTo(BigDecimal.TEN) > 0) {
            throw new AfriException("The spread is 0 to 10 percent", ResponseEnum.VALIDATION_ERROR);
        }
        FxSettings s = settingsRepository.findByTenantId(ctx.tenantId()).orElseGet(FxSettings::new);
        s.setTenantId(ctx.tenantId());
        s.setSpreadPercent(spreadPercent);
        if (gainAccount != null) s.setGainAccount(gainAccount);
        if (lossAccount != null) s.setLossAccount(lossAccount);
        if (s.getCreatedBy() == null) s.setCreatedBy(ctx.userId());
        return settingsRepository.save(s);
    }

    static int scale(String currency) {
        try {
            return Math.max(0, Currency.getInstance(currency).getDefaultFractionDigits());
        } catch (IllegalArgumentException e) {
            return 2;
        }
    }

    private static String code(String c) {
        String v = c == null ? "" : c.trim().toUpperCase(Locale.ROOT);
        if (!v.matches("[A-Z]{3}")) throw new AfriException("Use ISO 4217 currency codes (e.g. USD)", ResponseEnum.VALIDATION_ERROR);
        return v;
    }
}
