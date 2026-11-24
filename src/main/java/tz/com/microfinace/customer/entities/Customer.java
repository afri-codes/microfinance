package tz.com.microfinace.customer.entities;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * A customer of one institution (BP-07). The names, ID number, phone, email and date of birth are stored encrypted with
 * the institution's data key (NFR-SEC-02, BP-52); ID number, phone and email also carry a blind index for exact matching,
 * and the display name a set of blind-indexed word prefixes for name search.
 * Getters and setters work with plain values; values written before encryption are read from the legacy columns and
 * encrypted when the customer is next saved (or by the backfill). API responses still mask the ID number and phone.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "customers",
        uniqueConstraints = @UniqueConstraint(name = "uq_customers_tenant_no", columnNames = {"tenant_id", "customer_no"}),
        indexes = {
                @Index(name = "idx_customers_tenant_id_number_bidx", columnList = "tenant_id, id_number_bidx"),
                @Index(name = "idx_customers_tenant_phone_bidx", columnList = "tenant_id, phone_bidx"),
                @Index(name = "idx_customers_tenant_email_bidx", columnList = "tenant_id, email_bidx"),
                @Index(name = "idx_customers_tenant_status", columnList = "tenant_id, status")})
public class Customer extends BaseEntity<UUID> implements tz.com.microfinace.keySecrets.services.PersonalDataHolder {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_no", nullable = false, length = 30)
    private String customerNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CustomerType type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CustomerStatus status;
    @Column(name = "status_reason", length = 500)
    private String statusReason;
    /** End of a temporary block; null means until lifted. */
    @Column(name = "status_expires_at")
    private LocalDate statusExpiresAt;
    @Column(name = "branch_id")
    private UUID branchId;
    /** Relationship officer (a user id). */
    @Column(name = "officer_id")
    private UUID officerId;
    @Enumerated(EnumType.STRING)
    private CustomerSegment segment;
    /** Owned by the KYC module; NOT_STARTED until a KYC profile exists. */
    @Column(name = "kyc_status", length = 30)
    private String kycStatus = "NOT_STARTED";
    @Enumerated(EnumType.STRING)
    @Column(name = "created_channel")
    private OnboardingChannel createdChannel;

    // Individual (also the contact person of a business); names in plaintext only until encrypted (see the accessors)
    @Column(name = "first_name", length = 100)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyFirstName;
    @Column(name = "first_name_enc", length = 400)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String firstNameEnc;
    @Column(name = "middle_name", length = 100)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyMiddleName;
    @Column(name = "middle_name_enc", length = 400)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String middleNameEnc;
    @Column(name = "last_name", length = 100)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyLastName;
    @Column(name = "last_name_enc", length = 400)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String lastNameEnc;
    @Enumerated(EnumType.STRING)
    private Gender gender;
    @Column(name = "date_of_birth")
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private LocalDate legacyDateOfBirth;
    @Column(name = "date_of_birth_enc", length = 200)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String dateOfBirthEnc;
    @Enumerated(EnumType.STRING)
    @Column(name = "marital_status")
    private MaritalStatus maritalStatus;
    private Integer dependants;

    // Business
    @Column(name = "business_name", length = 200)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyBusinessName;
    @Column(name = "business_name_enc", length = 600)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String businessNameEnc;
    @Column(name = "tin", length = 40)
    private String tin;

    /** Display name: person's full name, business name or joint account name (see {@link #getDisplayName()}). */
    @Column(name = "display_name", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyDisplayName;
    @Column(name = "display_name_enc", length = 900)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String displayNameEnc;
    /** Blind indexes of the display name's word prefixes (2+ letters), for name search without the plaintext. */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "customer_name_tokens", joinColumns = @JoinColumn(name = "customer_id"),
            indexes = @Index(name = "idx_customer_name_tokens_token", columnList = "token_bidx"))
    @Column(name = "token_bidx", length = 64)
    @Setter(AccessLevel.NONE)
    private Set<String> nameTokens = new HashSet<>();
    @Enumerated(EnumType.STRING)
    @Column(name = "id_type")
    private IdType idType;
    /** National ID, passport or business registration number, upper-case without spaces (see {@link #getIdNumber()}). */
    @Column(name = "id_number", length = 60)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyIdNumber;
    @Column(name = "id_number_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String idNumberEnc;
    @Column(name = "id_number_bidx", length = 64)
    @Setter(AccessLevel.NONE)
    private String idNumberIndex;
    /** International format, e.g. +255712000001. */
    @Column(name = "phone", length = 20)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyPhone;
    @Column(name = "phone_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String phoneEnc;
    @Column(name = "phone_bidx", length = 64)
    @Setter(AccessLevel.NONE)
    private String phoneIndex;
    @Column(name = "email")
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyEmail;
    @Column(name = "email_enc", length = 500)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String emailEnc;
    @Column(name = "email_bidx", length = 64)
    @Setter(AccessLevel.NONE)
    private String emailIndex;
    @Column(name = "preferred_language", length = 10)
    private String preferredLanguage;
    @Column(name = "monthly_household_expenses", precision = 19, scale = 4)
    private BigDecimal monthlyHouseholdExpenses;
    @Column(length = 3)
    private String currency;

    /** Why the officer created this customer despite a possible duplicate (US-07-03). */
    @Column(name = "duplicate_justification", length = 500)
    private String duplicateJustification;
    /** Set when this record was merged into another (FR-CUS-12). */
    @Column(name = "merged_into_id")
    private UUID mergedIntoId;
    @Column(name = "activated_at")
    private LocalDateTime activatedAt;
    /** Personal data erased (data subject request or end of retention, BP-49/BP-50); the record remains for the accounts. */
    @Column(name = "erased_at")
    private LocalDateTime erasedAt;

    /** Holders of a JOINT customer: existing individual customers of the same institution. */
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "customer_joint_holders", joinColumns = @JoinColumn(name = "customer_id"),
            inverseJoinColumns = @JoinColumn(name = "holder_id"))
    private Set<Customer> jointHolders = new HashSet<>();

    @OneToMany(mappedBy = "customer", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("primaryAddress desc")
    private List<CustomerAddress> addresses = new ArrayList<>();
    @OneToMany(mappedBy = "customer", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<CustomerContact> contacts = new ArrayList<>();
    @OneToMany(mappedBy = "customer", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<HouseholdMember> householdMembers = new ArrayList<>();
    @OneToOne(mappedBy = "customer", cascade = CascadeType.ALL, orphanRemoval = true)
    private CustomerEmployment employment;
    @OneToOne(mappedBy = "customer", cascade = CascadeType.ALL, orphanRemoval = true)
    private CustomerBusinessProfile businessProfile;

    /** Once the customer is live, changes to identity data need approval (BP-07 controls). */
    public boolean isActivated() {
        return activatedAt != null;
    }

    public boolean isOpen() {
        return status != CustomerStatus.CLOSED;
    }

    // ---------------------------------------------------------------- encrypted personal data (BP-52)

    public String getFirstName() {
        return read("firstName", firstNameEnc, legacyFirstName);
    }

    public void setFirstName(String value) {
        if (java.util.Objects.equals(value, getFirstName()) && (firstNameEnc != null || value == null)) return;
        firstNameEnc = write("firstName", value);
        legacyFirstName = firstNameEnc == null ? value : null;
    }

    public String getMiddleName() {
        return read("middleName", middleNameEnc, legacyMiddleName);
    }

    public void setMiddleName(String value) {
        if (java.util.Objects.equals(value, getMiddleName()) && (middleNameEnc != null || value == null)) return;
        middleNameEnc = write("middleName", value);
        legacyMiddleName = middleNameEnc == null ? value : null;
    }

    public String getLastName() {
        return read("lastName", lastNameEnc, legacyLastName);
    }

    public void setLastName(String value) {
        if (java.util.Objects.equals(value, getLastName()) && (lastNameEnc != null || value == null)) return;
        lastNameEnc = write("lastName", value);
        legacyLastName = lastNameEnc == null ? value : null;
    }

    public String getBusinessName() {
        return read("businessName", businessNameEnc, legacyBusinessName);
    }

    public void setBusinessName(String value) {
        if (java.util.Objects.equals(value, getBusinessName()) && (businessNameEnc != null || value == null)) return;
        businessNameEnc = write("businessName", value);
        legacyBusinessName = businessNameEnc == null ? value : null;
    }

    public String getDisplayName() {
        return read("displayName", displayNameEnc, legacyDisplayName);
    }

    /** Also refreshes the name-search tokens. */
    public void setDisplayName(String value) {
        if (java.util.Objects.equals(value, getDisplayName()) && displayNameEnc != null && !nameTokens.isEmpty()) return;
        displayNameEnc = write("displayName", value);
        legacyDisplayName = displayNameEnc == null ? value : null;
        nameTokens.clear();
        for (String t : nameSearchTokens(value, false)) nameTokens.add(index("nameToken", t));
    }

    /**
     * The normalised words of a name (lower case, accents removed, letters and digits only). For indexing every prefix of
     * two or more characters of each word (so "Ashura" is found by "as", "ash" ... "ashura"); for a query, the words.
     */
    public static List<String> nameSearchTokens(String name, boolean query) {
        if (name == null || name.isBlank()) return List.of();
        String plain = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String w : plain.split("[^\\p{L}\\p{N}]+")) {
            if (w.length() < 2) continue;
            String word = w.length() > 30 ? w.substring(0, 30) : w;
            if (query) out.add(word);
            else for (int n = 2; n <= word.length(); n++) out.add(word.substring(0, n));
        }
        return new ArrayList<>(out);
    }

    /** Blind indexes of a name query's words, for {@code CustomerRepository.search}. */
    public static List<String> nameQueryIndexes(UUID tenantId, String query) {
        return nameSearchTokens(query, true).stream().map(t -> blindIndex(tenantId, "nameToken", t)).toList();
    }

    public String getIdNumber() {
        return read("idNumber", idNumberEnc, legacyIdNumber);
    }

    public void setIdNumber(String value) {
        if (java.util.Objects.equals(value, getIdNumber()) && idNumberEnc != null) return;
        idNumberEnc = write("idNumber", value);
        legacyIdNumber = idNumberEnc == null ? value : null;
        idNumberIndex = index("idNumber", value);
    }

    public String getPhone() {
        return read("phone", phoneEnc, legacyPhone);
    }

    public void setPhone(String value) {
        if (java.util.Objects.equals(value, getPhone()) && phoneEnc != null) return;
        phoneEnc = write("phone", value);
        legacyPhone = phoneEnc == null ? value : null;
        phoneIndex = index("phone", value);
    }

    public String getEmail() {
        return read("email", emailEnc, legacyEmail);
    }

    public void setEmail(String value) {
        if (java.util.Objects.equals(value, getEmail()) && emailEnc != null) return;
        emailEnc = write("email", value);
        legacyEmail = emailEnc == null ? value : null;
        emailIndex = index("email", normalizedEmail(value));
    }

    public LocalDate getDateOfBirth() {
        String v = read("dateOfBirth", dateOfBirthEnc, null);
        return v != null ? LocalDate.parse(v) : legacyDateOfBirth;
    }

    public void setDateOfBirth(LocalDate value) {
        if (java.util.Objects.equals(value, getDateOfBirth()) && dateOfBirthEnc != null) return;
        dateOfBirthEnc = write("dateOfBirth", value == null ? null : value.toString());
        legacyDateOfBirth = dateOfBirthEnc == null ? value : null;
    }

    /** Whether any personal field is still in a legacy plaintext column (the backfill re-saves these). */
    public boolean hasPlaintextPersonalData() {
        return legacyIdNumber != null || legacyPhone != null || legacyEmail != null || legacyDateOfBirth != null || legacyFirstName != null
                || legacyMiddleName != null || legacyLastName != null || legacyBusinessName != null || legacyDisplayName != null;
    }

    /** Moves legacy plaintext into the encrypted columns. */
    public void encryptPersonalData() {
        String id = getIdNumber(), phone = getPhone(), email = getEmail();
        String first = getFirstName(), middle = getMiddleName(), last = getLastName(), business = getBusinessName(), display = getDisplayName();
        LocalDate dob = getDateOfBirth();
        idNumberEnc = phoneEnc = emailEnc = dateOfBirthEnc = null;
        firstNameEnc = middleNameEnc = lastNameEnc = businessNameEnc = displayNameEnc = null;
        setIdNumber(id);
        setPhone(phone);
        setEmail(email);
        setDateOfBirth(dob);
        setFirstName(first);
        setMiddleName(middle);
        setLastName(last);
        setBusinessName(business);
        setDisplayName(display);
    }

    public static String normalizedEmail(String email) {
        return email == null || email.isBlank() ? null : email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private String read(String field, String encrypted, String legacy) {
        if (encrypted == null) return legacy;
        tz.com.microfinace.keySecrets.services.FieldCrypto crypto = tz.com.microfinace.keySecrets.services.FieldCrypto.get();
        if (crypto == null) throw new IllegalStateException("Field encryption is not available to read " + field);
        return crypto.decrypt(tenantId, "customer." + field, encrypted);
    }

    private String write(String field, String value) {
        tz.com.microfinace.keySecrets.services.FieldCrypto crypto = tz.com.microfinace.keySecrets.services.FieldCrypto.get();
        return crypto == null || value == null ? null : crypto.encrypt(tenantId, "customer." + field, value);
    }

    private String index(String field, String normalized) {
        return blindIndex(tenantId, field, normalized);
    }

    /**
     * Blind index of a normalised value (idNumber, phone or email), to match the indexed columns in queries; without
     * encryption (plain unit tests) the value itself.
     */
    public static String blindIndex(UUID tenantId, String field, String normalized) {
        tz.com.microfinace.keySecrets.services.FieldCrypto crypto = tz.com.microfinace.keySecrets.services.FieldCrypto.get();
        if (normalized == null) return null;
        return crypto == null ? normalized : crypto.index(tenantId, "customer." + field, normalized);
    }

    /**
     * Erasure by pseudonymisation (BP-49 step 5, BP-50): names, identifiers, contact details, addresses, household and
     * business data are removed; the customer number, status, branch and the accounts stay for the books.
     */
    public void pseudonymise(LocalDateTime at) {
        setFirstName(null);
        setMiddleName(null);
        setLastName(null);
        setBusinessName(null);
        tin = null;
        setDisplayName("Erased customer " + customerNo);
        setIdNumber(null);
        setPhone(null);
        setEmail(null);
        setDateOfBirth(null);
        idType = null;
        gender = null;
        maritalStatus = null;
        dependants = null;
        monthlyHouseholdExpenses = null;
        duplicateJustification = null;
        statusReason = "Personal data erased";
        addresses.clear();
        contacts.clear();
        householdMembers.clear();
        jointHolders.clear();
        employment = null;
        businessProfile = null;
        erasedAt = at;
    }
}
