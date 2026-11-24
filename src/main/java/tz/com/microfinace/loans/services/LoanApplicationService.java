package tz.com.microfinace.loans.services;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.*;
import tz.com.microfinace.loans.entities.ApplicationStatus;

import java.util.UUID;

/** Loan origination to disbursement (BP-17 to BP-22). Every step after the draft is taken by a different person. */
public interface LoanApplicationService {

    Page<ApplicationResponse> search(ApplicationStatus status, UUID customerId, UUID branchId, Pageable pageable, AuthContext ctx);

    /** Includes the pre-checks it does not pass yet. */
    ApplicationResponse get(UUID applicationId, AuthContext ctx);

    ApplicationResponse create(ApplicationRequest request, AuthContext ctx);

    /**
     * Embedded finance (API spec section 8): a partner's application under the customer's consent. It is a draft that
     * staff complete and decide as any other; the partner hears of the decision by webhook.
     */
    ApplicationResponse createForPartner(ApplicationRequest request, String clientId, String partnerReference, AuthContext ctx);

    /** A BNPL plan at checkout (BP-69): granted within the customer's limit and paid to the merchant payable at once. */
    record InstantLoanRequest(UUID customerId, UUID productId, java.math.BigDecimal amount, int tenure, tz.com.microfinace.product.entities.RepaymentFrequency frequency,
                              String purpose, tz.com.microfinace.loans.entities.Channel channel, String reference, UUID officerId) {
    }

    LoanResponse instantLoan(InstantLoanRequest request, AuthContext ctx);

    /** The schedule the application would get if paid out today (a Murabaha's profit is fixed from it, BP-67). */
    tz.com.microfinace.product.services.ScheduleCalculator.Schedule schedulePreview(UUID applicationId, AuthContext ctx);

    ApplicationResponse update(UUID applicationId, ApplicationRequest request, AuthContext ctx);

    /** Refused while any pre-check fails (eligibility, limits, arrears, savings ratio, affordability, guarantors, documents). */
    ApplicationResponse submit(UUID applicationId, AuthContext ctx);

    /** Credit analyst's recommendation and memo; never the loan officer who prepared it. */
    ApplicationResponse recommend(UUID applicationId, RecommendationRequest request, AuthContext ctx);

    /**
     * Approver's decision; never the maker or the recommender. Above the single-approver limit the branch's credit
     * committee votes and the application is approved once the quorum approves.
     */
    ApplicationResponse approve(UUID applicationId, String comment, AuthContext ctx);

    ApplicationResponse reject(UUID applicationId, String comment, AuthContext ctx);

    /** Back to the loan officer as a draft, for more information. */
    ApplicationResponse returnForChanges(UUID applicationId, String comment, AuthContext ctx);

    /** The customer accepted the offer before it expired (BP-21). */
    ApplicationResponse accept(UUID applicationId, AuthContext ctx);

    ApplicationResponse cancel(UUID applicationId, String reason, AuthContext ctx);

    /** Maker step: how the money is paid out; cash needs the requester's open till. */
    ApplicationResponse requestDisbursement(UUID applicationId, DisbursementRequest request, AuthContext ctx);

    /** Checker step: creates the loan, its schedule and journal, and pays out (BP-22). */
    LoanResponse authoriseDisbursement(UUID applicationId, AuthContext ctx);

    ApplicationResponse rejectDisbursement(UUID applicationId, String comment, AuthContext ctx);

    /** Scores the application again with the approved scorecard (after new information); its status does not change. */
    ApplicationScoring.Outcome rescore(UUID applicationId, AuthContext ctx);

    /** Marks a member's application as part of a group application (BP-32); the loan is then linked to the group. */
    void linkToGroup(UUID applicationId, UUID groupId, UUID groupApplicationId, AuthContext ctx);

    /** Records where the application was captured (FR-LON-01). */
    void markChannel(UUID applicationId, String channel, AuthContext ctx);

    record GuaranteeRequest(UUID applicationId, String applicationNo, UUID borrowerId, java.math.BigDecimal loanAmount, String currency,
                            java.math.BigDecimal guaranteedAmount, Boolean accepted, String status) {
    }

    /** Applications that name the customer as a guarantor and wait for the customer's decision (FR-CHN-04). */
    java.util.List<GuaranteeRequest> guaranteeRequestsFor(UUID tenantId, UUID customerId);

    /** What the customer already guarantees on running applications and loans. */
    java.math.BigDecimal guaranteeExposure(UUID tenantId, UUID customerId);

    /** The guarantor's own decision (BP-19 step, FR-CHN-04). */
    void guarantorDecision(UUID tenantId, UUID applicationId, UUID customerId, boolean accept);
}
