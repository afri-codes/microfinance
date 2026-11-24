package tz.com.microfinace.kyc.services;

import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.kyc.entities.RiskLevel;

import java.time.Period;
import java.util.LinkedHashSet;
import java.util.Set;

/** Risk-based KYC tiers (BP-08): documents each tier needs and how often it is reviewed. */
public final class KycRules {
    private KycRules() {
    }

    public static Set<DocumentType> requiredDocuments(KycTier tier, CustomerType type) {
        Set<DocumentType> docs = new LinkedHashSet<>();
        if (tier == KycTier.BASIC || type == CustomerType.JOINT) {
            return docs; // BASIC: verified ID number only; JOINT: each holder has their own KYC
        }
        if (type == CustomerType.BUSINESS) {
            docs.add(DocumentType.CERTIFICATE_OF_INCORPORATION);
            docs.add(DocumentType.PROOF_OF_ADDRESS);
            if (tier == KycTier.ENHANCED) docs.add(DocumentType.TAX_IDENTIFICATION_CERTIFICATE);
        } else {
            docs.add(DocumentType.NATIONAL_ID_OR_PASSPORT);
            docs.add(DocumentType.PASSPORT_PHOTO);
            docs.add(DocumentType.PROOF_OF_ADDRESS);
        }
        return docs;
    }

    public static Period reviewCycle(KycTier tier) {
        return switch (tier) {
            case BASIC -> Period.ofYears(3);
            case STANDARD -> Period.ofYears(2);
            case ENHANCED -> Period.ofYears(1);
        };
    }

    /** High-risk customers and PEPs always need enhanced due diligence. */
    public static boolean tierIsEnough(KycTier tier, RiskLevel risk, boolean pep) {
        return !(pep || risk == RiskLevel.HIGH) || tier == KycTier.ENHANCED;
    }
}
