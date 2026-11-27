package tz.com.microfinace.customer.services;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.*;
import tz.com.microfinace.customer.entities.ChangeRequestStatus;
import tz.com.microfinace.customer.entities.CustomerStatus;

import java.util.List;
import java.util.UUID;

/** Customers of the caller's institution (BP-07, BP-11). */
public interface CustomerService {

    /** Creates a PENDING_KYC customer with a new customer number, after duplicate checks (FR-CUS-02, FR-CUS-03). */
    CustomerDetail createCustomer(CustomerRequest request, AuthContext ctx);

    /**
     * Data migration (E-19): an existing member of the institution, created ACTIVE with channel MIGRATION and the same
     * identity, branch and duplicate checks as {@link #createCustomer}. KYC is recorded separately by the KYC package.
     */
    CustomerDetail importCustomer(UUID tenantId, CustomerRequest request, UUID actorId);

    /** When the relationship ended: the day the customer was last CLOSED, or null while open (retention clock, BP-50). */
    java.time.LocalDate closedOn(UUID tenantId, UUID customerId);

    /** Closed customers whose personal data has not been erased yet (retention purge candidates). */
    java.util.List<UUID> closedNotErased(UUID tenantId);

    /** Erases the customer's personal data by pseudonymisation (BP-49, BP-50); the caller checks retention and holds. */
    void eraseCustomer(UUID tenantId, UUID customerId, String reason, UUID actorId);

    /** Possible duplicates for the UI to warn about before saving; an ID match is blocking. */
    List<DuplicateMatch> checkDuplicates(DuplicateCheckRequest request, AuthContext ctx);

    Page<CustomerSummary> searchCustomers(String q, CustomerStatus status, UUID branchId, Pageable pageable, AuthContext ctx);

    CustomerDetail getCustomer(UUID customerId, AuthContext ctx);

    /** Unmasked ID, phone and date of birth; the view is logged. */
    CustomerPii getPii(UUID customerId, AuthContext ctx);

    /** Profile changes apply at once; identity changes of an active customer wait for approval. */
    CustomerUpdateResult updateCustomer(UUID customerId, CustomerRequest request, AuthContext ctx);

    /** Maker step for block, blacklist, lifting either (ACTIVE), deceased or closure. */
    ChangeRequestResponse requestStatusChange(UUID customerId, StatusChangeDto request, AuthContext ctx);

    /** Maker step to merge this customer (the duplicate) into a surviving record (FR-CUS-12). */
    ChangeRequestResponse requestMerge(UUID customerId, MergeDto request, AuthContext ctx);

    Page<ChangeRequestResponse> getChangeRequests(ChangeRequestStatus status, Pageable pageable, AuthContext ctx);

    /** Checker step; refused when the approver made the request. */
    ChangeRequestResponse approveChange(UUID requestId, String comment, AuthContext ctx);

    ChangeRequestResponse rejectChange(UUID requestId, String comment, AuthContext ctx);

    /** For the KYC module: activates a PENDING_KYC customer once KYC is approved (BP-07 step 9). */
    void activateAfterKyc(UUID tenantId, UUID customerId, UUID approverId);

    /** For the KYC module: unmasked identity data for checks and screening (never returned from an API). */
    CustomerKycView getForKyc(UUID tenantId, UUID customerId);

    /** Profile completeness, 0 to 100, with what is missing (BP-07). */
    ProfileCompleteness.Score completeness(UUID tenantId, UUID customerId);

    /** For the KYC module: records the customer's KYC status (SUBMITTED, REJECTED, EXPIRED ...). */
    void updateKycStatus(UUID tenantId, UUID customerId, String kycStatus);

    /** For the KYC module: customer ids of an institution, in pages, for re-screening after a list update. */
    Page<UUID> getOpenCustomerIds(UUID tenantId, Pageable pageable);

    /** For savings and loans: type, status, segment, age and branch for eligibility checks; joint holders for mandates. */
    CustomerProductView getForProducts(UUID tenantId, UUID customerId);

    /** For payments: the customer with this customer number, if any. */
    java.util.Optional<UUID> idByNumber(UUID tenantId, String customerNo);

    /** For notifications: phone, email and preferred language. */
    CustomerContactView getContact(UUID tenantId, UUID customerId);

    /** For the fieldOps package: number of open customers an officer looks after. */
    long countOpenByOfficer(UUID tenantId, UUID officerId);

    /** The open customers an officer looks after (the field app's portfolio, BP-31). */
    List<CustomerProductView> openByOfficer(UUID tenantId, UUID officerId);

    /** The active customer with this phone number (self-service sign-in, BP-42); matched on the blind index. */
    java.util.Optional<UUID> activeIdByPhone(UUID tenantId, String phone);

    /** True when the ID number given is the customer's (PIN reset, BP-42); compared on the blind index. */
    boolean idNumberMatches(UUID tenantId, UUID customerId, String idNumber);

    /** For the fieldOps package: hands every open customer of one officer to another (BP-03, BP-11); returns how many moved. */
    int reassignPortfolio(UUID tenantId, UUID fromOfficerId, UUID toOfficerId, UUID actorId);
}
