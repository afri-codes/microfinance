package tz.com.microfinace.DocumentManagement.entities;

/**
 * What a stored file is. Each type can have its own folder (file.upload.paths.&lt;TYPE&gt;); others go to a sub-folder
 * of file.upload-dir.
 */
public enum DocumentType {
    // Customer KYC (BP-08)
    NATIONAL_ID_OR_PASSPORT("National ID or Passport"),
    PROOF_OF_ADDRESS("Proof of Address"),
    PASSPORT_PHOTO("Passport Photo"),
    CUSTOMER_SIGNATURE("Customer Signature"),
    INCOME_PROOF("Pay Slip or Proof of Income"),
    // Business customers and institutions
    CERTIFICATE_OF_INCORPORATION("Certificate of Incorporation"),
    BUSINESS_LICENSE("Business License"),
    TAX_IDENTIFICATION_CERTIFICATE("Tax Identification Certificate"),
    VAT_REGISTRATION_CERTIFICATE("VAT Registration Certificate"),
    MEMORANDUM_AND_ARTICLES_OF_ASSOCIATION("Memorandum and Articles of Association"),
    POWER_OF_ATTORNEY("Power of Attorney"),
    BANK_REFERENCE_LETTER("Bank Reference Letter"),
    REGULATORY_CERTIFICATE("Regulatory Certificate"),
    // Lending (BP-19, BP-21)
    LOAN_AGREEMENT("Loan Agreement"),
    COLLATERAL_DOCUMENT("Collateral Document"),
    GUARANTOR_DOCUMENT("Guarantor Document"),
    // Groups (BP-10, BP-32)
    GROUP_CONSTITUTION("Group Constitution and By-laws"),
    MEETING_MINUTES("Meeting Minutes"),
    // Regulatory and social reporting (BP-40, BP-66)
    REGULATORY_RETURN("Regulatory Return as Submitted"),
    SOCIAL_PERFORMANCE_REPORT("Social Performance Report"),
    // Platform
    TENANT_LOGO("Institution Logo"),
    PORTAL_DOCUMENTS("Portal Documents"),
    OTHER("Other");

    private final String displayName;

    DocumentType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
