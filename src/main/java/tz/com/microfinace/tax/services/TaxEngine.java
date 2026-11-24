package tz.com.microfinace.tax.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.product.entities.FeeType;
import tz.com.microfinace.product.services.ProductTaxes;
import tz.com.microfinace.tax.entities.TaxRule;
import tz.com.microfinace.tax.repositories.TaxRuleRepository;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Tax rules per country and product (BP-57, FR-FIN-13): VAT or excise on fees and withholding on savings interest. The
 * rules in force replace a product's own rates wherever it is sold or serviced ({@link ProductTaxes}); with no rules the
 * product's rates apply as before.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TaxEngine implements ProductTaxes {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final TaxRuleRepository ruleRepository;
    private final TenantService tenantService;

    public record RuleRequest(TaxRule.TaxType taxType, TaxRule.Base base, UUID productId, FeeType feeType, BigDecimal rate, Boolean exempt,
                              LocalDate effectiveFrom, LocalDate effectiveTo, String legalReference) {
    }

    public record Decision(boolean approve, String reason) {
    }

    public record QuoteLine(TaxRule.TaxType taxType, BigDecimal rate, boolean exempt, BigDecimal tax, UUID ruleId, String legalReference) {
    }

    public record Quote(FeeType feeType, BigDecimal amount, List<QuoteLine> lines, BigDecimal totalTax) {
    }

    // ---------------------------------------------------------------- rules

    @Transactional(readOnly = true)
    public List<TaxRule> rules(AuthContext ctx) {
        return ruleRepository.findByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    @Transactional
    public TaxRule draft(RuleRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.taxType() == null || r.base() == null || r.legalReference() == null || r.legalReference().isBlank()) {
            throw new AfriException("Give the tax type, the base and the law it rests on", ResponseEnum.VALIDATION_ERROR);
        }
        boolean exempt = Boolean.TRUE.equals(r.exempt());
        BigDecimal rate = exempt ? BigDecimal.ZERO : r.rate();
        if (rate == null || rate.signum() < 0 || rate.compareTo(HUNDRED) >= 0) throw new AfriException("A rate from 0 to below 100%", ResponseEnum.VALIDATION_ERROR);
        if (r.base() == TaxRule.Base.SAVINGS_INTEREST && (r.taxType() != TaxRule.TaxType.WITHHOLDING || r.feeType() != null)) {
            throw new AfriException("Savings interest carries withholding tax only", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.base() == TaxRule.Base.FEE && r.taxType() == TaxRule.TaxType.WITHHOLDING) {
            throw new AfriException("Fees carry VAT or excise; withholding is on savings interest", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.taxType() == TaxRule.TaxType.STAMP_DUTY) throw new AfriException("Stamp duty on agreements is not calculated yet", ResponseEnum.VALIDATION_ERROR);
        LocalDate from = r.effectiveFrom() == null ? LocalDate.now() : r.effectiveFrom();
        if (r.effectiveTo() != null && r.effectiveTo().isBefore(from)) throw new AfriException("The rule ends before it starts", ResponseEnum.VALIDATION_ERROR);
        TaxRule t = new TaxRule();
        t.setTenantId(tenantId);
        t.setTaxType(r.taxType());
        t.setBase(r.base());
        t.setProductId(r.productId());
        t.setFeeType(r.feeType());
        t.setRate(rate.setScale(4, RoundingMode.HALF_UP));
        t.setExempt(exempt);
        t.setEffectiveFrom(from);
        t.setEffectiveTo(r.effectiveTo());
        t.setLegalReference(r.legalReference().trim());
        t.setCreatedBy(ctx.userId());
        return ruleRepository.save(t);
    }

    /**
     * Approved by someone else; an active rule of the same scope is ended the day before (or retired if it would start
     * later), so exactly one applies on any date.
     */
    @Transactional
    public TaxRule decide(UUID id, Decision d, AuthContext ctx) {
        TaxRule t = ruleRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Tax rule not found", ResponseEnum.NOT_FOUND));
        if (t.getStatus() != TaxRule.Status.DRAFT) throw new AfriException("The rule is " + t.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(t.getCreatedBy(), ctx.userId());
        if (d == null) throw new AfriException("Approve or reject", ResponseEnum.VALIDATION_ERROR);
        if (!d.approve()) {
            if (d.reason() == null || d.reason().isBlank()) throw new AfriException("Say why it is rejected", ResponseEnum.VALIDATION_ERROR);
            t.setStatus(TaxRule.Status.REJECTED);
            t.setDecisionReason(d.reason().trim());
            return ruleRepository.save(t);
        }
        for (TaxRule old : ruleRepository.findByTenantIdAndStatus(t.getTenantId(), TaxRule.Status.ACTIVE)) {
            if (old.getTaxType() != t.getTaxType() || old.getBase() != t.getBase() || !Objects.equals(old.getProductId(), t.getProductId())
                    || old.getFeeType() != t.getFeeType()) continue;
            if (old.getEffectiveTo() != null && old.getEffectiveTo().isBefore(t.getEffectiveFrom())) continue; // already over
            if (old.getEffectiveFrom().isBefore(t.getEffectiveFrom())) {
                old.setEffectiveTo(t.getEffectiveFrom().minusDays(1));
            } else {
                old.setStatus(TaxRule.Status.RETIRED);
            }
            ruleRepository.save(old);
        }
        t.setStatus(TaxRule.Status.ACTIVE);
        t.setApprovedBy(ctx.userId());
        t.setApprovedAt(LocalDateTime.now());
        t.setDecisionReason(d.reason() == null || d.reason().isBlank() ? null : d.reason().trim());
        log.info("Tax rule {} {} on {} ({}{}) at {}%{} from {} approved by {} in tenant {}", t.getId(), t.getTaxType(), t.getBase(),
                t.getProductId() == null ? "every product" : "product " + t.getProductId(), t.getFeeType() == null ? "" : ", " + t.getFeeType(), t.getRate(),
                t.isExempt() ? " (exempt)" : "", t.getEffectiveFrom(), ctx.userId(), t.getTenantId());
        return ruleRepository.save(t);
    }

    @Transactional
    public TaxRule retire(UUID id, LocalDate lastDay, AuthContext ctx) {
        TaxRule t = ruleRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Tax rule not found", ResponseEnum.NOT_FOUND));
        if (t.getStatus() == TaxRule.Status.DRAFT) {
            t.setStatus(TaxRule.Status.REJECTED);
            t.setDecisionReason("withdrawn by " + ctx.userId());
            return ruleRepository.save(t);
        }
        if (t.getStatus() != TaxRule.Status.ACTIVE) throw new AfriException("The rule is " + t.getStatus(), ResponseEnum.VALIDATION_ERROR);
        LocalDate end = lastDay == null ? LocalDate.now() : lastDay;
        if (end.isBefore(LocalDate.now().minusDays(1))) throw new AfriException("A rule is not ended in the past: postings already used it", ResponseEnum.VALIDATION_ERROR);
        t.setEffectiveTo(end);
        log.info("Tax rule {} ends on {} ({})", t.getId(), end, ctx.userId());
        return ruleRepository.save(t);
    }

    /**
     * Draft rules for the institution's country, to check with its tax adviser and approve: VAT exemption of financial
     * services and withholding on interest in Tanzania; excise on fees and withholding on interest in Kenya.
     */
    @Transactional
    public List<TaxRule> starter(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        String country = tenantService.getTenant(tenantId).getCountryCode();
        List<RuleRequest> drafts = switch (country == null ? "" : country) {
            case "TZ" -> List.of(
                    new RuleRequest(TaxRule.TaxType.VAT, TaxRule.Base.FEE, null, null, BigDecimal.ZERO, true, null, null,
                            "VAT Act 2014, Schedule (exempt supplies): financial services"),
                    new RuleRequest(TaxRule.TaxType.WITHHOLDING, TaxRule.Base.SAVINGS_INTEREST, null, null, BigDecimal.TEN, false, null, null,
                            "Income Tax Act 2004, s.82 and First Schedule: interest paid to residents"));
            case "KE" -> List.of(
                    new RuleRequest(TaxRule.TaxType.EXCISE, TaxRule.Base.FEE, null, null, BigDecimal.valueOf(20), false, null, null,
                            "Excise Duty Act 2015, First Schedule: fees charged by financial institutions"),
                    new RuleRequest(TaxRule.TaxType.WITHHOLDING, TaxRule.Base.SAVINGS_INTEREST, null, null, BigDecimal.valueOf(15), false, null, null,
                            "Income Tax Act (Cap 470), Third Schedule: interest paid to residents"));
            default -> throw new AfriException("No starter rules for country " + country + "; add the rules one by one", ResponseEnum.VALIDATION_ERROR);
        };
        List<TaxRule> out = new ArrayList<>();
        for (RuleRequest r : drafts) out.add(draft(r, ctx));
        return out;
    }

    // ---------------------------------------------------------------- applying the rules

    @Override
    @Transactional(readOnly = true)
    public Rates ratesFor(UUID tenantId, UUID productId, LocalDate on) {
        List<TaxRule> inForce = ruleRepository.findByTenantIdAndStatus(tenantId, TaxRule.Status.ACTIVE).stream().filter(r -> r.inForce(on))
                .filter(r -> r.getProductId() == null || r.getProductId().equals(productId)).toList();
        if (inForce.isEmpty()) return null;
        Map<FeeType, BigDecimal> fees = new EnumMap<>(FeeType.class);
        for (FeeType ft : FeeType.values()) {
            Collection<TaxRule> picked = pick(inForce.stream().filter(r -> r.getBase() == TaxRule.Base.FEE && (r.getFeeType() == null || r.getFeeType() == ft)).toList());
            if (!picked.isEmpty()) fees.put(ft, picked.stream().map(TaxEngine::effective).reduce(BigDecimal.ZERO, BigDecimal::add));
        }
        Collection<TaxRule> wht = pick(inForce.stream().filter(r -> r.getBase() == TaxRule.Base.SAVINGS_INTEREST).toList());
        return new Rates(fees, wht.isEmpty() ? null : wht.stream().map(TaxEngine::effective).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    /** The indirect taxes a fee of the product carries on the date and their rates: how a posted fee tax splits by type. */
    @Transactional(readOnly = true)
    public Map<TaxRule.TaxType, BigDecimal> indirectRates(UUID tenantId, UUID productId, LocalDate on) {
        List<TaxRule> inForce = ruleRepository.findByTenantIdAndStatus(tenantId, TaxRule.Status.ACTIVE).stream().filter(r -> r.inForce(on))
                .filter(r -> r.getBase() == TaxRule.Base.FEE && (r.getProductId() == null || r.getProductId().equals(productId))).toList();
        Map<TaxRule.TaxType, BigDecimal> out = new EnumMap<>(TaxRule.TaxType.class);
        pick(inForce).forEach(r -> {
            if (effective(r).signum() > 0) out.put(r.getTaxType(), effective(r));
        });
        return out;
    }

    @Transactional(readOnly = true)
    public Quote quote(UUID productId, FeeType feeType, BigDecimal amount, LocalDate on, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (feeType == null || amount == null || amount.signum() <= 0) throw new AfriException("Give the fee type and a positive amount", ResponseEnum.VALIDATION_ERROR);
        LocalDate day = on == null ? LocalDate.now() : on;
        List<TaxRule> inForce = ruleRepository.findByTenantIdAndStatus(tenantId, TaxRule.Status.ACTIVE).stream().filter(r -> r.inForce(day))
                .filter(r -> r.getBase() == TaxRule.Base.FEE && (r.getProductId() == null || r.getProductId().equals(productId))
                        && (r.getFeeType() == null || r.getFeeType() == feeType)).toList();
        List<QuoteLine> lines = pick(inForce).stream().map(r -> new QuoteLine(r.getTaxType(), effective(r), r.isExempt(),
                amount.multiply(effective(r)).divide(HUNDRED, 2, RoundingMode.HALF_UP), r.getId(), r.getLegalReference())).toList();
        return new Quote(feeType, amount, lines, lines.stream().map(QuoteLine::tax).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    /** Per tax type the most specific rule (product and fee type before product, before fee type, before all); ties: the latest start. */
    static Collection<TaxRule> pick(List<TaxRule> candidates) {
        Map<TaxRule.TaxType, TaxRule> best = new EnumMap<>(TaxRule.TaxType.class);
        for (TaxRule r : candidates) {
            best.merge(r.getTaxType(), r, (a, b) -> a.specificity() != b.specificity() ? (a.specificity() > b.specificity() ? a : b)
                    : a.getEffectiveFrom().isAfter(b.getEffectiveFrom()) ? a : b);
        }
        return best.values();
    }

    private static BigDecimal effective(TaxRule r) {
        return r.isExempt() ? BigDecimal.ZERO : r.getRate();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
