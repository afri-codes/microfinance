package tz.com.microfinace.accounting.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.entities.AccountType;
import tz.com.microfinace.accounting.entities.GlAccount;
import tz.com.microfinace.accounting.repositories.GlAccountRepository;

import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GlAccountDirectoryImpl implements GlAccountDirectory {
    private final GlAccountRepository accountRepository;

    @Override
    @Transactional
    public void ensureDefaultAccount(UUID tenantId, String code, UUID actorId) {
        if (accountRepository.findByTenantIdAndCodeIgnoreCase(tenantId, code).isPresent()) return;
        DefaultChart.Account d = DefaultChart.ACCOUNTS.stream().filter(a -> a.code().equals(code)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(code + " is not in the default chart"));
        GlAccount a = new GlAccount();
        a.setTenantId(tenantId);
        a.setCode(d.code());
        a.setName(d.name());
        a.setType(d.type());
        a.setHeader(false);
        a.setParentId(d.parentCode() == null ? null : accountRepository.findByTenantIdAndCodeIgnoreCase(tenantId, d.parentCode())
                .filter(p -> p.isHeader() && p.getType() == d.type()).map(GlAccount::getId).orElse(null));
        a.setStatus(tz.com.microfinace.accounting.entities.AccountStatus.ACTIVE);
        a.setCreatedBy(actorId);
        accountRepository.save(a);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> postingProblem(UUID tenantId, String code, AccountType expectedType) {
        GlAccount account = accountRepository.findByTenantIdAndCodeIgnoreCase(tenantId, code).orElse(null);
        if (account == null) return Optional.of("account " + code + " does not exist");
        if (account.isHeader()) return Optional.of(code + " is a header account");
        if (!account.isActive()) return Optional.of("account " + code + " is inactive");
        if (expectedType != null && account.getType() != expectedType) {
            return Optional.of(code + " is " + account.getType() + ", expected " + expectedType);
        }
        return Optional.empty();
    }
}
