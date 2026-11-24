package tz.com.microfinace.kyc.services;

import tz.com.microfinace.kyc.entities.ListCategory;
import tz.com.microfinace.kyc.entities.RiskLevel;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** For transaction monitoring (BP-61): a customer's risk and screening state, payee screening, and risk raised by AML cases. */
public interface CustomerRiskDirectory {

    /**
     * @param risk                the KYC risk level (empty before KYC)
     * @param potentialMatch      a screening hit not yet resolved
     * @param confirmedSanctioned a confirmed sanctions or blacklist match
     */
    record CustomerRisk(RiskLevel risk, boolean pep, boolean potentialMatch, boolean confirmedSanctioned) {
    }

    record NameHit(String listName, ListCategory category, String matchedName, BigDecimal score) {
    }

    CustomerRisk risk(UUID tenantId, UUID customerId);

    /** A counterparty's name (payee, sender) against the sanctions, PEP and blacklist entries; nothing is stored. */
    List<NameHit> screenName(UUID tenantId, String name);

    /** After an AML case (BP-38 step 7): the customer's risk becomes HIGH. */
    void raiseRisk(UUID tenantId, UUID customerId, String reason);
}
