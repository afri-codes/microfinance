package tz.com.microfinace.savings.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.entities.AccountType;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.savings.dto.EndOfDayResult;
import tz.com.microfinace.savings.dto.SavingsSettingsDto;
import tz.com.microfinace.savings.entities.SavingsSettings;
import tz.com.microfinace.savings.repositories.SavingsSettingsRepository;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static tz.com.microfinace.savings.services.SavingsServiceImpl.requireTenant;

/** Savings operating settings and the manual end-of-day run of an institution. */
@Service
@Slf4j
@RequiredArgsConstructor
public class SavingsSettingsService {
    private final SavingsSettingsRepository settingsRepository;
    private final GlAccountDirectory glAccountDirectory;
    private final SavingsEndOfDay endOfDay;

    @Transactional(readOnly = true)
    public SavingsSettingsDto getSettings(AuthContext ctx) {
        return settingsRepository.findByTenantId(requireTenant(ctx)).map(SavingsSettingsService::dto)
                .orElseGet(() -> new SavingsSettingsDto(SavingsBook.DEFAULT_CASH, SavingsBook.DEFAULT_MOBILE_MONEY, SavingsBook.DEFAULT_BANK, null, null));
    }

    @Transactional
    public SavingsSettingsDto updateSettings(SavingsSettingsDto request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        List<String> problems = new ArrayList<>();
        for (String code : List.of(request.getCashAccountCode(), request.getMobileMoneyAccountCode(), request.getBankAccountCode())) {
            glAccountDirectory.postingProblem(tenantId, code.trim(), AccountType.ASSET).ifPresent(problems::add);
        }
        if (!problems.isEmpty()) {
            throw new AfriException(String.join("; ", problems), ResponseEnum.VALIDATION_ERROR);
        }
        SavingsSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            SavingsSettings fresh = new SavingsSettings();
            fresh.setTenantId(tenantId);
            fresh.setCreatedBy(ctx.userId());
            return fresh;
        });
        s.setCashAccountCode(request.getCashAccountCode().trim());
        s.setMobileMoneyAccountCode(request.getMobileMoneyAccountCode().trim());
        s.setBankAccountCode(request.getBankAccountCode().trim());
        s.setWithdrawalApprovalLimit(request.getWithdrawalApprovalLimit());
        s.setLargeCashThreshold(request.getLargeCashThreshold());
        s.setUpdatedBy(ctx.userId());
        log.info("Savings settings of tenant {} changed by {}", tenantId, ctx.userId());
        return dto(settingsRepository.save(s));
    }

    /** Runs end-of-day for a completed date (default yesterday); safe to repeat. */
    public EndOfDayResult runEndOfDay(LocalDate date, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate day = date == null ? LocalDate.now().minusDays(1) : date;
        if (!day.isBefore(LocalDate.now())) {
            throw new AfriException("End-of-day runs for a day that has ended", ResponseEnum.VALIDATION_ERROR);
        }
        return endOfDay.run(tenantId, day, ctx.userId());
    }

    private static SavingsSettingsDto dto(SavingsSettings s) {
        return new SavingsSettingsDto(s.getCashAccountCode(), s.getMobileMoneyAccountCode(), s.getBankAccountCode(),
                s.getWithdrawalApprovalLimit(), s.getLargeCashThreshold());
    }
}
