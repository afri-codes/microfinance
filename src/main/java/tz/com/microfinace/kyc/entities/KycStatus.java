package tz.com.microfinace.kyc.entities;

/** KYC status (MF-DEV-03 kyc_profiles). UNDER_REVIEW = first approval given, waiting for the enhanced due diligence approval. */
public enum KycStatus {
    NOT_STARTED, SUBMITTED, UNDER_REVIEW, RETURNED, APPROVED, REJECTED, REVIEW_DUE, EXPIRED
}
