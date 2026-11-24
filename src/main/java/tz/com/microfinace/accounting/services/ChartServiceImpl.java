package tz.com.microfinace.accounting.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.dto.GlAccountRequest;
import tz.com.microfinace.accounting.dto.GlAccountResponse;
import tz.com.microfinace.accounting.dto.GlAccountUpdateRequest;
import tz.com.microfinace.accounting.entities.*;
import tz.com.microfinace.accounting.repositories.AccountTotals;
import tz.com.microfinace.accounting.repositories.GlAccountRepository;
import tz.com.microfinace.accounting.repositories.JournalLineRepository;
import tz.com.microfinace.auth.services.AuthContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class ChartServiceImpl implements ChartService {
    static final LocalDate BEGINNING = LocalDate.of(1900, 1, 1);

    private final GlAccountRepository accountRepository;
    private final JournalLineRepository lineRepository;

    @Override
    @Transactional
    public List<GlAccountResponse> getAccounts(AccountType type, boolean includeInactive, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        ensureDefaultChart(tenantId, ctx.userId());
        return accountRepository.findByTenantIdOrderByCode(tenantId).stream()
                .filter(a -> type == null || a.getType() == type)
                .filter(a -> includeInactive || a.isActive())
                .map(GlAccountResponse::from).toList();
    }

    @Override
    @Transactional
    public List<GlAccountResponse> getTree(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        ensureDefaultChart(tenantId, ctx.userId());
        List<GlAccount> all = accountRepository.findByTenantIdOrderByCode(tenantId);
        Map<UUID, GlAccountResponse> byId = new LinkedHashMap<>();
        all.forEach(a -> {
            GlAccountResponse node = GlAccountResponse.from(a);
            node.setChildren(new ArrayList<>());
            byId.put(a.getId(), node);
        });
        List<GlAccountResponse> roots = new ArrayList<>();
        for (GlAccount a : all) {
            GlAccountResponse parent = a.getParentId() == null ? null : byId.get(a.getParentId());
            (parent == null ? roots : parent.getChildren()).add(byId.get(a.getId()));
        }
        return roots;
    }

    @Override
    @Transactional(readOnly = true)
    public GlAccountResponse getAccount(UUID accountId, AuthContext ctx) {
        return GlAccountResponse.from(find(accountId, ctx));
    }

    @Override
    @Transactional
    public GlAccountResponse createAccount(GlAccountRequest request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        ensureDefaultChart(tenantId, ctx.userId());
        String code = request.getCode().trim().toUpperCase(Locale.ROOT);
        if (accountRepository.existsByTenantIdAndCodeIgnoreCase(tenantId, code)) {
            throw new AfriException("Account code " + code + " is already used", ResponseEnum.VALIDATION_ERROR);
        }
        GlAccount account = new GlAccount();
        account.setTenantId(tenantId);
        account.setCode(code);
        account.setName(request.getName().trim());
        account.setType(request.getType());
        account.setHeader(Boolean.TRUE.equals(request.getHeader()));
        account.setCurrency(request.getCurrency());
        account.setStatus(AccountStatus.ACTIVE);
        account.setDescription(blankToNull(request.getDescription()));
        account.setParentId(checkParent(tenantId, request.getParentId(), request.getType(), null));
        account.setCreatedBy(ctx.userId());
        log.info("GL account {} {} created by {}", code, account.getName(), ctx.userId());
        return GlAccountResponse.from(accountRepository.save(account));
    }

    @Override
    @Transactional
    public GlAccountResponse updateAccount(UUID accountId, GlAccountUpdateRequest request, AuthContext ctx) {
        GlAccount account = find(accountId, ctx);
        account.setName(request.getName().trim());
        account.setDescription(blankToNull(request.getDescription()));
        account.setParentId(checkParent(account.getTenantId(), request.getParentId(), account.getType(), account.getId()));
        account.setUpdatedBy(ctx.userId());
        return GlAccountResponse.from(accountRepository.save(account));
    }

    @Override
    @Transactional
    public GlAccountResponse deactivateAccount(UUID accountId, AuthContext ctx) {
        GlAccount account = find(accountId, ctx);
        if (!account.isActive()) {
            throw new AfriException("The account is already inactive", ResponseEnum.VALIDATION_ERROR);
        }
        if (account.getSystemAccount() != null) {
            throw new AfriException(account.getCode() + " is the " + account.getSystemAccount() + " account and stays active", ResponseEnum.VALIDATION_ERROR);
        }
        if (accountRepository.existsByTenantIdAndParentIdAndStatus(account.getTenantId(), account.getId(), AccountStatus.ACTIVE)) {
            throw new AfriException("Deactivate its sub-accounts first", ResponseEnum.VALIDATION_ERROR);
        }
        // empty in every book: an IFRS-only allowance balance is still a balance
        BigDecimal balance = Book.views().stream().map(book -> lineRepository.totals(account.getTenantId(), BEGINNING, LocalDate.of(9999, 12, 31),
                        EnumSet.allOf(JournalSource.class), null, Book.view(book)).stream()
                .filter(t -> t.accountId().equals(account.getId())).map(AccountTotals::net).reduce(BigDecimal.ZERO, BigDecimal::add))
                .filter(b -> b.signum() != 0).findFirst().orElse(BigDecimal.ZERO);
        if (balance.signum() != 0) {
            throw new AfriException(account.getCode() + " has a balance of " + balance.toPlainString() + "; clear it first", ResponseEnum.VALIDATION_ERROR);
        }
        account.setStatus(AccountStatus.INACTIVE);
        account.setUpdatedBy(ctx.userId());
        log.info("GL account {} deactivated by {}", account.getCode(), ctx.userId());
        return GlAccountResponse.from(accountRepository.save(account));
    }

    @Override
    @Transactional
    public GlAccountResponse activateAccount(UUID accountId, AuthContext ctx) {
        GlAccount account = find(accountId, ctx);
        if (account.getParentId() != null) {
            accountRepository.findById(account.getParentId()).filter(p -> !p.isActive()).ifPresent(p -> {
                throw new AfriException("Activate " + p.getCode() + " first", ResponseEnum.VALIDATION_ERROR);
            });
        }
        account.setStatus(AccountStatus.ACTIVE);
        account.setUpdatedBy(ctx.userId());
        return GlAccountResponse.from(accountRepository.save(account));
    }

    @Override
    @Transactional
    public void ensureDefaultChart(UUID tenantId, UUID actorId) {
        if (accountRepository.existsByTenantId(tenantId)) {
            return;
        }
        Map<String, UUID> ids = new HashMap<>();
        for (DefaultChart.Account d : DefaultChart.ACCOUNTS) { // parents come before their children
            GlAccount a = new GlAccount();
            a.setTenantId(tenantId);
            a.setCode(d.code());
            a.setName(d.name());
            a.setType(d.type());
            a.setHeader(d.header());
            a.setParentId(d.parentCode() == null ? null : ids.get(d.parentCode()));
            a.setStatus(AccountStatus.ACTIVE);
            a.setSystemAccount(d.systemAccount());
            a.setCreatedBy(actorId);
            ids.put(d.code(), accountRepository.save(a).getId());
        }
        log.info("Default chart of accounts ({} accounts) loaded for tenant {}", ids.size(), tenantId);
    }

    /** A parent is an active header account of the same type, and never the account itself or one below it. */
    private UUID checkParent(UUID tenantId, UUID parentId, AccountType type, UUID self) {
        if (parentId == null) {
            return null;
        }
        GlAccount parent = accountRepository.findByIdAndTenantId(parentId, tenantId)
                .orElseThrow(() -> new AfriException("Parent account not found", ResponseEnum.VALIDATION_ERROR));
        if (!parent.isHeader()) throw new AfriException(parent.getCode() + " is not a header account", ResponseEnum.VALIDATION_ERROR);
        if (parent.getType() != type) throw new AfriException("The parent must also be a " + type + " account", ResponseEnum.VALIDATION_ERROR);
        if (!parent.isActive()) throw new AfriException(parent.getCode() + " is inactive", ResponseEnum.VALIDATION_ERROR);
        for (GlAccount p = parent; p != null; p = p.getParentId() == null ? null : accountRepository.findById(p.getParentId()).orElse(null)) {
            if (p.getId().equals(self)) {
                throw new AfriException("An account cannot be placed under itself or one of its sub-accounts", ResponseEnum.VALIDATION_ERROR);
            }
        }
        return parent.getId();
    }

    private GlAccount find(UUID accountId, AuthContext ctx) {
        // Another institution's account is "not found", so its existence is not revealed
        return accountRepository.findByIdAndTenantId(accountId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Account not found", ResponseEnum.NOT_FOUND));
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("The ledger belongs to an institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
