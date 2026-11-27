package tz.com.microfinace.accounting.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.entities.FixedAsset;
import tz.com.microfinace.accounting.repositories.FixedAssetRepository;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * Fixed-asset register and month-end depreciation (BP-34 end-of-month additions). The purchase itself is booked by a
 * manual journal (Dr asset, Cr bank); the register then depreciates each asset straight-line at every month end:
 * Dr depreciation expense, Cr accumulated depreciation, one journal per asset and month (idempotent on both).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FixedAssets {
    private final FixedAssetRepository repository;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;

    public record AssetRequest(String name, UUID branchId, String currency, BigDecimal cost, BigDecimal residualValue, Integer usefulLifeMonths,
                               LocalDate acquiredOn, String assetAccount) {
    }

    @Transactional
    public FixedAsset register(AssetRequest r, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        if (r == null || r.name() == null || r.name().isBlank() || r.cost() == null || r.cost().signum() <= 0 || r.usefulLifeMonths() == null
                || r.usefulLifeMonths() < 1 || r.acquiredOn() == null || r.currency() == null) {
            throw new AfriException("Give the name, currency, cost, useful life in months and acquisition date", ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal residual = r.residualValue() == null ? BigDecimal.ZERO : r.residualValue();
        if (residual.signum() < 0 || residual.compareTo(r.cost()) >= 0) throw new AfriException("The residual value is below the cost", ResponseEnum.VALIDATION_ERROR);
        if (r.acquiredOn().isAfter(LocalDate.now())) throw new AfriException("An asset is registered once acquired", ResponseEnum.VALIDATION_ERROR);
        FixedAsset a = new FixedAsset();
        a.setTenantId(tenantId);
        a.setAssetNo(DocumentNumbers.next("FA", no -> repository.existsByTenantIdAndAssetNo(tenantId, no)));
        a.setName(r.name().trim());
        a.setBranchId(r.branchId());
        a.setCurrency(r.currency().trim().toUpperCase());
        a.setCost(r.cost());
        a.setResidualValue(residual);
        a.setUsefulLifeMonths(r.usefulLifeMonths());
        a.setAcquiredOn(r.acquiredOn());
        if (r.assetAccount() != null && !r.assetAccount().isBlank()) a.setAssetAccount(r.assetAccount().trim());
        a.setCreatedBy(ctx.userId());
        return repository.save(a);
    }

    @Transactional(readOnly = true)
    public List<FixedAsset> list(AuthContext ctx) {
        return repository.findByTenantIdOrderByAssetNo(tenant(ctx));
    }

    @Transactional
    public FixedAsset dispose(UUID id, LocalDate on, AuthContext ctx) {
        FixedAsset a = repository.findByIdAndTenantId(id, tenant(ctx)).orElseThrow(() -> new AfriException("Asset not found", ResponseEnum.NOT_FOUND));
        if (a.getStatus() == FixedAsset.Status.DISPOSED) throw new AfriException("The asset is already disposed", ResponseEnum.VALIDATION_ERROR);
        a.setStatus(FixedAsset.Status.DISPOSED);
        a.setDisposedOn(on == null ? LocalDate.now() : on);
        log.info("Asset {} disposed by {}; book value {} to be cleared by journal", a.getAssetNo(), ctx.userId(), a.bookValue());
        return repository.save(a);
    }

    /** The month's straight-line charge, never taking the book value below the residual value. */
    static BigDecimal charge(FixedAsset a) {
        BigDecimal monthly = a.getCost().subtract(a.getResidualValue()).divide(BigDecimal.valueOf(a.getUsefulLifeMonths()), 2, RoundingMode.HALF_UP);
        BigDecimal left = a.getCost().subtract(a.getResidualValue()).subtract(a.getAccumulatedDepreciation());
        return monthly.min(left).max(BigDecimal.ZERO);
    }

    /** Month end (end-of-day step DEPRECIATION): every active asset acquired before this month is depreciated once. */
    @Transactional
    public String monthEnd(UUID tenantId, LocalDate date, UUID actorId) {
        YearMonth month = YearMonth.from(date);
        int n = 0;
        BigDecimal total = BigDecimal.ZERO;
        for (FixedAsset a : repository.findByTenantIdAndStatusOrderByAssetNo(tenantId, FixedAsset.Status.ACTIVE)) {
            if (!YearMonth.from(a.getAcquiredOn()).isBefore(month) || month.toString().equals(a.getDepreciatedTo())) continue;
            BigDecimal amount = charge(a);
            if (amount.signum() > 0) {
                glAccounts.ensureDefaultAccount(tenantId, a.getExpenseAccount(), actorId);
                glAccounts.ensureDefaultAccount(tenantId, a.getAccumulatedAccount(), actorId);
                postingService.post(new PostingService.Posting(tenantId, "DEPRECIATION:" + a.getId() + ":" + month, "DEPRECIATION", date,
                        "Depreciation " + month + " " + a.getAssetNo() + " " + a.getName(), a.getCurrency(), List.of(
                        new PostingService.Line(a.getExpenseAccount(), a.getBranchId(), amount, null, null, null, a.getAssetNo()),
                        new PostingService.Line(a.getAccumulatedAccount(), a.getBranchId(), null, amount, null, null, a.getAssetNo())), actorId));
                a.setAccumulatedDepreciation(a.getAccumulatedDepreciation().add(amount));
                total = total.add(amount);
                n++;
            }
            a.setDepreciatedTo(month.toString());
            if (charge(a).signum() == 0) a.setStatus(FixedAsset.Status.FULLY_DEPRECIATED);
            repository.save(a);
        }
        return n == 0 ? null : n + " asset(s) depreciated, " + total.toPlainString();
    }

    private static UUID tenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Fixed assets belong to an institution", ResponseEnum.VALIDATION_ERROR);
        return ctx.tenantId();
    }
}
