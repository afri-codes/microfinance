package tz.com.microfinace.openBanking.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.LoanResponse;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.openBanking.entities.ObAccessLog;
import tz.com.microfinace.openBanking.entities.ObToken;
import tz.com.microfinace.openBanking.repositories.ObAccessLogRepository;
import tz.com.microfinace.savings.dto.TransactionResponse;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;

/**
 * The open banking resources (API spec section 8), read under a consent: the accounts the customer chose, their
 * balances and transactions, and loans with their schedule. Every call is logged, refused ones too.
 */
@Service
@RequiredArgsConstructor
public class OpenBankingApi {
    private final AuthorizationServer as;
    private final ObAccessLogRepository logRepository;
    private final SavingsDirectory savingsDirectory;
    private final SavingsService savingsService;
    private final LoanPortfolio loanPortfolio;
    private final LoanService loanService;

    public record Account(String accountId, String type, String number, String currency) {
    }

    public record Balance(String accountId, BigDecimal amount, String currency, String type) {
    }

    public record Transactions(String accountId, List<Map<String, Object>> transactions, String nextCursor) {
    }

    public <T> T call(String authorization, String dpop, String method, String path, String scope, Function<AuthorizationServer.Access, T> body) {
        AuthorizationServer.Access a = null;
        try {
            a = as.access(authorization, dpop, method, path, scope);
            T out = body.apply(a);
            log(a, method, path, 200, null);
            return out;
        } catch (AfriException e) {
            int status = e.getMessage() != null && e.getMessage().startsWith("insufficient_scope") ? 403 : a == null ? 401 : 404;
            if (a != null) log(a, method, path, status, e.getMessage());
            else { // refused before the consent was established: still attribute it to the token's client
                var t = as.tokenOf(authorization);
                log(t.map(ObToken::getClientId).orElse(null), t.map(ObToken::getConsentId).orElse(null), null, method, path, status, e.getMessage());
            }
            throw e;
        }
    }

    public List<Account> accounts(AuthorizationServer.Access a) {
        UUID tenantId = a.consent().getTenantId();
        Set<UUID> customer = Set.of(a.consent().getCustomerId());
        List<Account> out = new ArrayList<>();
        savingsDirectory.openAccountsOfCustomers(tenantId, customer).stream().filter(x -> a.covers(x.accountId()))
                .forEach(x -> out.add(new Account(x.accountId().toString(), "SAVINGS", mask(x.accountNo()), x.currency())));
        loanPortfolio.activeSummaries(tenantId, customer).stream().filter(l -> a.covers(l.loanId()))
                .forEach(l -> out.add(new Account(l.loanId().toString(), "LOAN", mask(l.loanNo()), l.currency())));
        return out;
    }

    public List<Balance> balances(AuthorizationServer.Access a, UUID accountId) {
        own(a, accountId);
        UUID tenantId = a.consent().getTenantId();
        Optional<SavingsDirectory.AccountBalance> s = savingsDirectory.balance(tenantId, accountId);
        if (s.isPresent()) return List.of(new Balance(accountId.toString(), s.get().balance(), s.get().currency(), "LEDGER"));
        return loanPortfolio.summary(tenantId, accountId).map(l -> List.of(new Balance(accountId.toString(), l.outstanding(), l.currency(), "OUTSTANDING"),
                new Balance(accountId.toString(), l.nextDueAmount(), l.currency(), "NEXT_DUE"))).orElseThrow(this::notFound);
    }

    /** Savings transactions of the last 90 days, newest first, 50 a page (cursor = offset). */
    public Transactions transactions(AuthorizationServer.Access a, UUID accountId, String cursor) {
        own(a, accountId);
        if (savingsDirectory.balance(a.consent().getTenantId(), accountId).isEmpty()) throw notFound();
        List<TransactionResponse> all = new ArrayList<>(savingsService.statement(accountId, LocalDate.now().minusDays(90), LocalDate.now(), system(a)).getTransactions());
        Collections.reverse(all);
        int from = cursor == null ? 0 : Integer.parseInt(cursor), to = Math.min(all.size(), from + 50);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (TransactionResponse t : all.subList(Math.min(from, all.size()), to)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("transactionId", t.getId());
            m.put("bookingDate", t.getBusinessDate());
            m.put("amount", t.getAmount());
            m.put("creditDebit", t.getDirection());
            m.put("type", t.getType());
            m.put("balanceAfter", t.getBalanceAfter());
            rows.add(m);
        }
        return new Transactions(accountId.toString(), rows, to < all.size() ? String.valueOf(to) : null);
    }

    public Map<String, Object> loan(AuthorizationServer.Access a, UUID loanId) {
        own(a, loanId);
        LoanResponse l = loanService.get(loanId, system(a));
        if (!a.consent().getCustomerId().equals(l.getCustomerId())) throw notFound();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("loanId", l.getId());
        m.put("product", l.getProductName());
        m.put("currency", l.getCurrency());
        m.put("principal", l.getPrincipal());
        m.put("outstanding", l.getTotalOutstanding());
        m.put("status", l.getStatus());
        m.put("nextDueDate", l.getNextDueDate());
        m.put("nextDueAmount", l.getNextDueAmount());
        m.put("schedule", l.getSchedule());
        return m;
    }

    private void own(AuthorizationServer.Access a, UUID id) {
        if (id == null || !a.covers(id)) throw notFound();
    }

    private static AuthContext system(AuthorizationServer.Access a) {
        return new AuthContext(null, a.consent().getTenantId(), null, "SYSTEM");
    }

    private AfriException notFound() {
        return new AfriException("not found under this consent", ResponseEnum.NOT_FOUND);
    }

    private static String mask(String no) {
        return no == null || no.length() < 4 ? no : "****" + no.substring(no.length() - 4);
    }

    public void log(AuthorizationServer.Access a, String method, String path, int status, String error) {
        log(a.client().getClientId(), a.consent().getId(), a.consent().getTenantId(), method, path, status, error);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void log(String clientId, UUID consentId, UUID tenantId, String method, String path, int status, String error) {
        ObAccessLog l = new ObAccessLog();
        l.setClientId(clientId);
        l.setConsentId(consentId);
        l.setTenantId(tenantId);
        l.setMethod(method);
        l.setPath(path.length() > 200 ? path.substring(0, 200) : path);
        l.setStatus(status);
        l.setError(error == null ? null : error.substring(0, Math.min(200, error.length())));
        logRepository.save(l);
    }
}
