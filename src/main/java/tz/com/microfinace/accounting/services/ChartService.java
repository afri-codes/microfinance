package tz.com.microfinace.accounting.services;

import tz.com.microfinace.accounting.dto.GlAccountRequest;
import tz.com.microfinace.accounting.dto.GlAccountResponse;
import tz.com.microfinace.accounting.dto.GlAccountUpdateRequest;
import tz.com.microfinace.accounting.entities.AccountType;

import java.util.List;
import java.util.UUID;
import tz.com.microfinace.auth.services.AuthContext;

/** The institution's chart of accounts. A default chart is loaded on activation (or first use). */
public interface ChartService {

    List<GlAccountResponse> getAccounts(AccountType type, boolean includeInactive, AuthContext ctx);

    /** Nested from the top-level accounts. */
    List<GlAccountResponse> getTree(AuthContext ctx);

    GlAccountResponse getAccount(UUID accountId, AuthContext ctx);

    GlAccountResponse createAccount(GlAccountRequest request, AuthContext ctx);

    GlAccountResponse updateAccount(UUID accountId, GlAccountUpdateRequest request, AuthContext ctx);

    /** Refused while the account has a balance or active sub-accounts, and for accounts the ledger needs. */
    GlAccountResponse deactivateAccount(UUID accountId, AuthContext ctx);

    GlAccountResponse activateAccount(UUID accountId, AuthContext ctx);

    /** Loads the default chart if the institution has no accounts yet. */
    void ensureDefaultChart(UUID tenantId, UUID actorId);
}
