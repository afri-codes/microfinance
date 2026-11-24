package tz.com.microfinace.kyc.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.kyc.entities.KycTierLimit;
import tz.com.microfinace.kyc.repositories.KycTierLimitRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * KYC tier cumulative limits (BP-13 step 2, BP-14): a deposit is refused when it would take the customer's savings in
 * that currency above the tier's balance cap or this month's deposits above its monthly cap; a withdrawal when today's
 * withdrawals would pass the daily cap. The customer is told to complete a deeper KYC.
 */
@Service
@RequiredArgsConstructor
public class KycLimits {
    private final KycTierLimitRepository limitRepository;
    private final KycService kycService;
    @PersistenceContext
    private EntityManager entityManager;

    public record LimitRequest(KycTier tier, String currency, BigDecimal maxBalance, BigDecimal maxMonthlyCredits, BigDecimal maxDailyDebits) {
    }

    /** Why this deposit cannot be taken, if it cannot. */
    @Transactional(readOnly = true)
    public Optional<String> creditRefusal(UUID tenantId, UUID customerId, String currency, BigDecimal amount) {
        KycTier tier = kycService.approvedTier(tenantId, customerId).orElse(KycTier.BASIC);
        Optional<KycTierLimit> limit = limitRepository.findByTenantIdAndTierAndCurrency(tenantId, tier, currency);
        if (limit.isEmpty()) return Optional.empty();
        KycTierLimit l = limit.get();
        if (l.getMaxBalance() != null) {
            BigDecimal balance = sum("select coalesce(sum(s.ledgerBalance), 0) from SavingsAccount s where s.tenantId = :t and s.customerId = :c and s.currency = :ccy"
                    + " and s.status <> tz.com.microfinace.savings.entities.SavingsAccountStatus.CLOSED", tenantId, customerId, currency, null);
            if (balance.add(amount).compareTo(l.getMaxBalance()) > 0) {
                return Optional.of("This deposit would take the customer's savings above " + currency + " " + l.getMaxBalance().toPlainString()
                        + ", the limit for " + tier + " KYC; complete a deeper KYC first");
            }
        }
        if (l.getMaxMonthlyCredits() != null) {
            BigDecimal month = sum("select coalesce(sum(x.amount), 0) from SavingsTransaction x, SavingsAccount s where x.accountId = s.id and s.tenantId = :t"
                    + " and s.customerId = :c and s.currency = :ccy and x.type = tz.com.microfinace.savings.entities.TransactionType.DEPOSIT"
                    + " and x.status = tz.com.microfinace.savings.entities.TransactionStatus.POSTED and x.businessDate >= :from", tenantId, customerId, currency, LocalDate.now().withDayOfMonth(1));
            if (month.add(amount).compareTo(l.getMaxMonthlyCredits()) > 0) {
                return Optional.of("Deposits this month would pass " + currency + " " + l.getMaxMonthlyCredits().toPlainString() + ", the limit for " + tier
                        + " KYC; complete a deeper KYC first");
            }
        }
        return Optional.empty();
    }

    /** Why this withdrawal cannot be made, if it cannot. Withdrawals waiting for approval count. */
    @Transactional(readOnly = true)
    public Optional<String> debitRefusal(UUID tenantId, UUID customerId, String currency, BigDecimal amount) {
        KycTier tier = kycService.approvedTier(tenantId, customerId).orElse(KycTier.BASIC);
        Optional<KycTierLimit> limit = limitRepository.findByTenantIdAndTierAndCurrency(tenantId, tier, currency);
        if (limit.isEmpty() || limit.get().getMaxDailyDebits() == null) return Optional.empty();
        BigDecimal today = sum("select coalesce(sum(x.amount), 0) from SavingsTransaction x, SavingsAccount s where x.accountId = s.id and s.tenantId = :t"
                + " and s.customerId = :c and s.currency = :ccy and x.type = tz.com.microfinace.savings.entities.TransactionType.WITHDRAWAL"
                + " and x.status in (tz.com.microfinace.savings.entities.TransactionStatus.POSTED, tz.com.microfinace.savings.entities.TransactionStatus.PENDING_APPROVAL)"
                + " and x.businessDate >= :from", tenantId, customerId, currency, LocalDate.now());
        if (today.add(amount).compareTo(limit.get().getMaxDailyDebits()) > 0) {
            return Optional.of("Withdrawals today would pass " + currency + " " + limit.get().getMaxDailyDebits().toPlainString() + ", the daily limit for " + tier
                    + " KYC; complete a deeper KYC first");
        }
        return Optional.empty();
    }

    @Transactional(readOnly = true)
    public List<KycTierLimit> limits(AuthContext ctx) {
        return limitRepository.findByTenantIdOrderByCurrencyAscTierAsc(requireTenant(ctx));
    }

    @Transactional
    public KycTierLimit save(LimitRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.tier() == null || r.currency() == null || r.currency().isBlank()) throw new AfriException("Give the tier and the currency", ResponseEnum.VALIDATION_ERROR);
        for (BigDecimal x : new BigDecimal[]{r.maxBalance(), r.maxMonthlyCredits(), r.maxDailyDebits()}) {
            if (x != null && x.signum() <= 0) throw new AfriException("Limits are positive (leave one empty for no limit)", ResponseEnum.VALIDATION_ERROR);
        }
        String ccy = r.currency().trim().toUpperCase();
        // a deeper tier never gets less room than a shallower one
        for (KycTier other : KycTier.values()) {
            if (other == r.tier()) continue;
            Optional<KycTierLimit> o = limitRepository.findByTenantIdAndTierAndCurrency(tenantId, other, ccy);
            if (o.isEmpty()) continue;
            boolean deeper = r.tier().ordinal() > other.ordinal();
            if (tighter(r.maxBalance(), o.get().getMaxBalance(), deeper) || tighter(r.maxMonthlyCredits(), o.get().getMaxMonthlyCredits(), deeper)
                    || tighter(r.maxDailyDebits(), o.get().getMaxDailyDebits(), deeper)) {
                throw new AfriException(r.tier() + " cannot allow " + (deeper ? "less" : "more") + " than " + other, ResponseEnum.VALIDATION_ERROR);
            }
        }
        KycTierLimit l = limitRepository.findByTenantIdAndTierAndCurrency(tenantId, r.tier(), ccy).orElseGet(() -> {
            KycTierLimit x = new KycTierLimit();
            x.setTenantId(tenantId);
            x.setTier(r.tier());
            x.setCurrency(ccy);
            return x;
        });
        l.setMaxBalance(r.maxBalance());
        l.setMaxMonthlyCredits(r.maxMonthlyCredits());
        l.setMaxDailyDebits(r.maxDailyDebits());
        l.setUpdatedBy(ctx.userId());
        return limitRepository.save(l);
    }

    /** For a deeper tier: its limit is below the shallower one's (empty = unlimited). */
    static boolean tighter(BigDecimal mine, BigDecimal other, boolean deeper) {
        BigDecimal deep = deeper ? mine : other, shallow = deeper ? other : mine;
        if (deep == null) return false;
        return shallow == null || deep.compareTo(shallow) < 0;
    }

    private BigDecimal sum(String jpql, UUID tenantId, UUID customerId, String currency, LocalDate from) {
        var q = entityManager.createQuery(jpql, BigDecimal.class).setParameter("t", tenantId).setParameter("c", customerId).setParameter("ccy", currency);
        if (from != null) q.setParameter("from", from);
        BigDecimal v = q.getSingleResult();
        return v == null ? BigDecimal.ZERO : v;
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
