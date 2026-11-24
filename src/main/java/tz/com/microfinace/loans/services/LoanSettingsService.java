package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.entities.AccountType;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.LoanEndOfDayResult;
import tz.com.microfinace.loans.dto.LoanSettingsDto;
import tz.com.microfinace.loans.entities.LoanSettings;
import tz.com.microfinace.loans.repositories.LoanSettingsRepository;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static tz.com.microfinace.loans.services.LoanApplicationServiceImpl.requireTenant;

/** Lending settings and the manual end-of-day run of an institution. */
@Service
@RequiredArgsConstructor
public class LoanSettingsService {
    private final LoanSettingsRepository settingsRepository;
    private final GlAccountDirectory glAccountDirectory;
    private final LoanBook book;
    private final LoanEndOfDay endOfDay;

    @Transactional(readOnly = true)
    public LoanSettingsDto getSettings(AuthContext ctx) {
        return dto(book.settings(requireTenant(ctx)));
    }

    @Transactional
    public LoanSettingsDto updateSettings(LoanSettingsDto r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        List<String> problems = new ArrayList<>();
        for (String code : List.of(r.getCashAccountCode(), r.getMobileMoneyAccountCode(), r.getBankAccountCode())) {
            glAccountDirectory.postingProblem(tenantId, code.trim(), AccountType.ASSET).ifPresent(problems::add);
        }
        if (!problems.isEmpty()) throw new AfriException(String.join("; ", problems), ResponseEnum.VALIDATION_ERROR);
        LoanSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            LoanSettings fresh = new LoanSettings();
            fresh.setTenantId(tenantId);
            fresh.setCreatedBy(ctx.userId());
            return fresh;
        });
        s.setSingleApproverLimit(r.getSingleApproverLimit());
        s.setMaxInstalmentToIncomePercent(r.getMaxInstalmentToIncomePercent());
        s.setOfferValidityDays(r.getOfferValidityDays());
        s.setCashAccountCode(r.getCashAccountCode().trim());
        s.setMobileMoneyAccountCode(r.getMobileMoneyAccountCode().trim());
        s.setBankAccountCode(r.getBankAccountCode().trim());
        s.setEirPrepayment(r.getEirPrepayment() != null ? r.getEirPrepayment() : tz.com.microfinace.loans.entities.EirPrepayment.PROPORTIONAL);
        s.setUpdatedBy(ctx.userId());
        return dto(settingsRepository.save(s));
    }

    /** Runs end-of-day for a completed date (default yesterday); safe to repeat. */
    public LoanEndOfDayResult runEndOfDay(LocalDate date, AuthContext ctx) {
        LocalDate day = date == null ? LocalDate.now().minusDays(1) : date;
        if (!day.isBefore(LocalDate.now())) {
            throw new AfriException("End-of-day runs for a day that has ended", ResponseEnum.VALIDATION_ERROR);
        }
        return endOfDay.run(requireTenant(ctx), day, ctx.userId());
    }

    private static LoanSettingsDto dto(LoanSettings s) {
        return new LoanSettingsDto(s.getSingleApproverLimit(), s.getMaxInstalmentToIncomePercent(), s.getOfferValidityDays(), s.getCashAccountCode(),
                s.getMobileMoneyAccountCode(), s.getBankAccountCode(),
                s.getEirPrepayment() != null ? s.getEirPrepayment() : tz.com.microfinace.loans.entities.EirPrepayment.PROPORTIONAL);
    }
}
