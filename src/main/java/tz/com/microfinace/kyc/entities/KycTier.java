package tz.com.microfinace.kyc.entities;

/** Risk-based KYC depth (BP-08): BASIC = phone and verified ID number; STANDARD = ID copy, photo and address proof; ENHANCED = STANDARD plus source of funds (and registration and tax documents for a business). */
public enum KycTier {
    BASIC, STANDARD, ENHANCED
}
