package tz.com.microfinace.accounting.services;

import tz.com.microfinace.accounting.entities.AccountType;

import java.util.Optional;
import java.util.UUID;

/** For other packages (products): checks an account code before it is relied on. Depends only on the account table. */
public interface GlAccountDirectory {

    /**
     * Why the code cannot take postings, e.g. "account 1299 does not exist", "1200 is a header account", or empty.
     * @param expectedType the class the account should be in, or null to accept any
     */
    Optional<String> postingProblem(UUID tenantId, String code, AccountType expectedType);

    /**
     * Adds a posting account of the default chart that an older chart lacks (e.g. 2440 migration clearing, added after
     * the institution's chart was loaded), under its default parent when that exists. Does nothing when the code exists.
     */
    void ensureDefaultAccount(UUID tenantId, String code, UUID actorId);
}
