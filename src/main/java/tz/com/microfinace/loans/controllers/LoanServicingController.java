package tz.com.microfinace.loans.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.ApplicationRequest;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.services.CoolingOffService;
import tz.com.microfinace.loans.services.RestructureService;
import tz.com.microfinace.loans.services.SettlementOfferService;
import tz.com.microfinace.loans.services.TopUpService;

import java.util.UUID;

/** Changes to a running loan: restructuring (BP-24), top-ups (BP-25), cooling-off cancellation (BP-65) and settlement offers (BP-28). */
@Tag(name = "Loan Servicing Controller", description = "Restructure and reschedule, top-up and refinance, cooling-off, settlement offers, lending rules")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/loan-servicing")
public class LoanServicingController {
    private final RestructureService restructureService;
    private final TopUpService topUpService;
    private final CoolingOffService coolingOffService;
    private final SettlementOfferService offerService;
    private final tz.com.microfinace.loans.services.MoratoriumService moratoriumService;
    private final tz.com.microfinace.loans.services.TopUpCampaignService campaignService;
    private final tz.com.microfinace.loans.services.TrancheService trancheService;
    private final tz.com.microfinace.loans.services.ClearanceCertificate clearanceCertificate;
    private final tz.com.microfinace.savings.services.SavingsDirectory savingsDirectory;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record CodeRequest(String code) {
    }

    public record PaperRequest(UUID signedFileId) {
    }

    public record CommentRequest(String comment) {
    }

    // ---------------------------------------------------------------- rules

    @Operation(summary = "Lending rules", description = "Restructure limit and cure, top-up eligibility, cooling-off days (BR-23, BR-24)")
    @Permission(name = "View Lending Rules", code = "VIEW_LENDING_RULES")
    @GetMapping("/rules")
    public ResponseEntity<?> rules(Authentication a) {
        return apiResponseUtil.getResponse(restructureService.rules(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update lending rules")
    @Permission(name = "Update Lending Rules", code = "UPDATE_LENDING_RULES")
    @PutMapping("/rules")
    public ResponseEntity<?> updateRules(@RequestBody RestructureService.RulesDto request, Authentication a) {
        return apiResponseUtil.getResponse(restructureService.updateRules(request, ctx(a)), ResponseEnum.SUCCESS);
    }

    // ---------------------------------------------------------------- restructure

    @Operation(summary = "Simulate a restructure", description = "The new schedule and what is capitalised, without saving anything")
    @Permission(name = "Simulate Restructure", code = "SIMULATE_RESTRUCTURE")
    @PostMapping("/loans/{id}/restructures/simulate")
    public ResponseEntity<?> simulate(@PathVariable UUID id, @RequestBody RestructureService.Request request, Authentication a) {
        return apiResponseUtil.getResponse(restructureService.simulate(id, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request a restructure", description = "Needs the borrower's acceptance, then approval by someone else")
    @Permission(name = "Request Restructure", code = "REQUEST_RESTRUCTURE")
    @PostMapping("/loans/{id}/restructures")
    public ResponseEntity<?> request(@PathVariable UUID id, @RequestBody RestructureService.Request request, Authentication a) {
        return apiResponseUtil.getResponse(restructureService.request(id, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Restructures of a loan")
    @Permission(name = "View Restructures", code = "VIEW_RESTRUCTURES")
    @GetMapping("/loans/{id}/restructures")
    public ResponseEntity<?> ofLoan(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(restructureService.ofLoan(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Schedule versions of a loan", description = "Each schedule replaced by a restructure, kept as it was")
    @Permission(name = "View Schedule Versions", code = "VIEW_SCHEDULE_VERSIONS")
    @GetMapping("/loans/{id}/schedule-versions")
    public ResponseEntity<?> versions(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(restructureService.versions(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Restructures waiting for acceptance or approval")
    @Permission(name = "View Pending Restructures", code = "VIEW_PENDING_RESTRUCTURES")
    @GetMapping("/restructures/pending")
    public ResponseEntity<?> pending(Authentication a) {
        return apiResponseUtil.getResponse(restructureService.pending(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Send the borrower the acceptance code", description = "By SMS, with the new terms")
    @Permission(name = "Send Restructure Code", code = "SEND_RESTRUCTURE_CODE")
    @PostMapping("/restructures/{id}/send-code")
    public ResponseEntity<?> sendCode(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(restructureService.sendCode(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Record the borrower's acceptance by code")
    @Permission(name = "Accept Restructure", code = "ACCEPT_RESTRUCTURE")
    @PostMapping("/restructures/{id}/accept")
    public ResponseEntity<?> accept(@PathVariable UUID id, @RequestBody CodeRequest request, Authentication a) {
        return apiResponseUtil.getResponse(restructureService.accept(id, request.code(), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Record the borrower's signed addendum")
    @Permission(name = "Accept Restructure On Paper", code = "ACCEPT_RESTRUCTURE_ON_PAPER")
    @PostMapping("/restructures/{id}/accept-on-paper")
    public ResponseEntity<?> acceptOnPaper(@PathVariable UUID id, @RequestBody PaperRequest request, Authentication a) {
        return apiResponseUtil.getResponse(restructureService.acceptOnPaper(id, request.signedFileId(), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve and apply a restructure", description = "Not by the requester, nor by who approved the original loan")
    @Permission(name = "Approve Restructure", code = "APPROVE_RESTRUCTURE")
    @PostMapping("/restructures/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, @RequestBody(required = false) CommentRequest request, Authentication a) {
        return apiResponseUtil.getResponse(restructureService.approve(id, request == null ? null : request.comment(), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a restructure")
    @Permission(name = "Reject Restructure", code = "REJECT_RESTRUCTURE")
    @PostMapping("/restructures/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable UUID id, @RequestBody CommentRequest request, Authentication a) {
        return apiResponseUtil.getResponse(restructureService.reject(id, request.comment(), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Clearance certificate (PDF)", description = "For a loan closed paid off, settled early or refinanced (BP-26)")
    @Permission(name = "Download Clearance Certificate", code = "DOWNLOAD_CLEARANCE_CERTIFICATE")
    @GetMapping(value = "/loans/{id}/clearance-certificate", produces = org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> clearance(@PathVariable UUID id, Authentication a) {
        return ResponseEntity.ok().header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"clearance-" + id + ".pdf\"")
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF).body(clearanceCertificate.pdf(id, ctx(a)));
    }

    @Operation(summary = "The restructure addendum (PDF)", description = "Old remaining schedule against the new; its SHA-256 is recorded at request")
    @Permission(name = "Download Restructure Addendum", code = "DOWNLOAD_RESTRUCTURE_ADDENDUM")
    @GetMapping(value = "/restructures/{id}/addendum", produces = org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> addendum(@PathVariable UUID id, Authentication a) {
        return ResponseEntity.ok().header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"addendum-" + id + ".pdf\"")
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF).body(restructureService.addendum(id, ctx(a)));
    }

    // ---------------------------------------------------------------- bulk moratorium

    @Operation(summary = "Propose a bulk moratorium", description = "Disaster or seasonal relief for every active loan in the branches (and product) up to a DPD")
    @Permission(name = "Propose Moratorium", code = "PROPOSE_MORATORIUM")
    @PostMapping("/moratoria")
    public ResponseEntity<?> proposeMoratorium(@RequestBody tz.com.microfinace.loans.services.MoratoriumService.BatchRequest request, Authentication a) {
        return apiResponseUtil.getResponse(moratoriumService.propose(request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Bulk moratoria")
    @Permission(name = "View Moratoria", code = "VIEW_MORATORIA")
    @GetMapping("/moratoria")
    public ResponseEntity<?> moratoria(Authentication a) {
        return apiResponseUtil.getResponse(moratoriumService.list(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Loans a moratorium would cover", description = "Count, amount and the first 50")
    @Permission(name = "Preview Moratorium", code = "PREVIEW_MORATORIUM")
    @GetMapping("/moratoria/{id}")
    public ResponseEntity<?> previewMoratorium(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(moratoriumService.preview(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve and apply a moratorium", description = "Not by who proposed it; each loan is applied on its own, the skipped are listed")
    @Permission(name = "Approve Moratorium", code = "APPROVE_MORATORIUM")
    @PostMapping("/moratoria/{id}/approve")
    public ResponseEntity<?> approveMoratorium(@PathVariable UUID id, @RequestBody(required = false) CommentRequest request, Authentication a) {
        return apiResponseUtil.getResponse(moratoriumService.decide(id, true, request == null ? null : request.comment(), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a moratorium")
    @Permission(name = "Reject Moratorium", code = "REJECT_MORATORIUM")
    @PostMapping("/moratoria/{id}/reject")
    public ResponseEntity<?> rejectMoratorium(@PathVariable UUID id, @RequestBody(required = false) CommentRequest request, Authentication a) {
        return apiResponseUtil.getResponse(moratoriumService.decide(id, false, request == null ? null : request.comment(), ctx(a)), ResponseEnum.SUCCESS);
    }

    // ---------------------------------------------------------------- top-up campaigns

    @Operation(summary = "Run a pre-approved top-up campaign", description = "SMS offers (with marketing consent) to every loan that passes the top-up rules; dryRun lists them only")
    @Permission(name = "Run Top Up Campaign", code = "RUN_TOP_UP_CAMPAIGN")
    @PostMapping("/top-up-campaigns")
    public ResponseEntity<?> campaign(@RequestBody tz.com.microfinace.loans.services.TopUpCampaignService.CampaignRequest request, Authentication a) {
        return apiResponseUtil.getResponse(campaignService.run(request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Offers of a campaign", description = "Sent, not sent (and why), taken")
    @Permission(name = "View Top Up Offers", code = "VIEW_TOP_UP_OFFERS")
    @GetMapping("/top-up-campaigns/{campaign}")
    public ResponseEntity<?> campaignOffers(@PathVariable String campaign, Authentication a) {
        return apiResponseUtil.getResponse(campaignService.offers(campaign, ctx(a)), ResponseEnum.SUCCESS);
    }

    // ---------------------------------------------------------------- top-up

    @Operation(summary = "Can the loan be topped up", description = "Share repaid, lateness, open top-ups; with today's payoff")
    @Permission(name = "View Top Up Eligibility", code = "VIEW_TOP_UP_ELIGIBILITY")
    @GetMapping("/loans/{id}/top-up")
    public ResponseEntity<?> eligibility(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(topUpService.eligibility(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Draft a top-up application", description = "Pays off the loan at disbursement; then the normal approval")
    @Permission(name = "Create Top Up", code = "CREATE_TOP_UP")
    @PostMapping("/loans/{id}/top-up")
    public ResponseEntity<?> topUp(@PathVariable UUID id, @RequestBody ApplicationRequest request, Authentication a) {
        return apiResponseUtil.getResponse(topUpService.create(id, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    // ---------------------------------------------------------------- cooling-off

    @Operation(summary = "Cooling-off quote", description = "What the borrower returns to cancel today, and whether they still can")
    @Permission(name = "View Cooling Off Quote", code = "VIEW_COOLING_OFF_QUOTE")
    @GetMapping("/loans/{id}/cooling-off")
    public ResponseEntity<?> coolingOff(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(coolingOffService.quote(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Cancel the loan in the cooling-off period", description = "The amount must be today's quote")
    @Permission(name = "Cancel Loan Cooling Off", code = "CANCEL_LOAN_COOLING_OFF")
    @PostMapping("/loans/{id}/cooling-off/cancel")
    public ResponseEntity<?> cancel(@PathVariable UUID id, @RequestBody RepaymentRequest request, Authentication a) {
        return apiResponseUtil.getResponse(coolingOffService.cancel(id, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    // ---------------------------------------------------------------- settlement offers

    @Operation(summary = "Propose a settlement offer", description = "A discount on penalties and interest if settled by a date; never on principal")
    @Permission(name = "Propose Settlement Offer", code = "PROPOSE_SETTLEMENT_OFFER")
    @PostMapping("/loans/{id}/settlement-offers")
    public ResponseEntity<?> propose(@PathVariable UUID id, @RequestBody SettlementOfferService.OfferRequest request, Authentication a) {
        return apiResponseUtil.getResponse(offerService.propose(id, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Settlement offers waiting for approval")
    @Permission(name = "View Settlement Offers", code = "VIEW_SETTLEMENT_OFFERS")
    @GetMapping("/settlement-offers/pending")
    public ResponseEntity<?> proposed(Authentication a) {
        return apiResponseUtil.getResponse(offerService.proposed(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve a settlement offer", description = "Not by who proposed it; the early settlement quote then shows the discount")
    @Permission(name = "Approve Settlement Offer", code = "APPROVE_SETTLEMENT_OFFER")
    @PostMapping("/settlement-offers/{id}/approve")
    public ResponseEntity<?> approveOffer(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(offerService.decide(id, true, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a settlement offer")
    @Permission(name = "Reject Settlement Offer", code = "REJECT_SETTLEMENT_OFFER")
    @PostMapping("/settlement-offers/{id}/reject")
    public ResponseEntity<?> rejectOffer(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(offerService.decide(id, false, ctx(a)), ResponseEnum.SUCCESS);
    }

    public record TrancheDecision(Boolean approve, String comment) {
    }

    public record AutoSweepRequest(Boolean on) {
    }

    @Operation(summary = "Auto-sweep a savings account", description = "With the holder's written instruction: deposits first pay their overdue instalments (BP-13)")
    @Permission(name = "Set Savings Auto Sweep", code = "SET_SAVINGS_AUTO_SWEEP")
    @PutMapping("/auto-sweep/{savingsAccountId}")
    public ResponseEntity<?> autoSweep(@PathVariable UUID savingsAccountId, @RequestBody AutoSweepRequest body, Authentication a) {
        AuthContext c = ctx(a);
        if (c.tenantId() == null) throw new afriUtils.responses.AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        savingsDirectory.setAutoSweep(c.tenantId(), savingsAccountId, Boolean.TRUE.equals(body.on()), c.userId());
        return apiResponseUtil.getResponse(java.util.Map.of("savingsAccountId", savingsAccountId, "autoSweep", Boolean.TRUE.equals(body.on())), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Plan tranches", description = "Between approval and the payout request: the first tranche (empty to pay at once); the product must allow tranches")
    @Permission(name = "Plan Loan Tranches", code = "PLAN_LOAN_TRANCHES")
    @PutMapping("/applications/{id}/tranches")
    public ResponseEntity<?> planTranches(@PathVariable UUID id, @RequestBody tz.com.microfinace.loans.services.TrancheService.PlanRequest body, Authentication a) {
        return apiResponseUtil.getResponse(trancheService.plan(id, body, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Tranches of a loan", description = "Approved, paid out, undrawn and each tranche")
    @Permission(name = "View Loan Tranches", code = "VIEW_LOAN_TRANCHES")
    @GetMapping("/loans/{id}/tranches")
    public ResponseEntity<?> tranches(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(trancheService.view(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request the next tranche", description = "Amount up to the undrawn balance, channel, reference, the condition it met")
    @Permission(name = "Request Loan Tranche", code = "REQUEST_LOAN_TRANCHE")
    @PostMapping("/loans/{id}/tranches")
    public ResponseEntity<?> requestTranche(@PathVariable UUID id, @RequestBody tz.com.microfinace.loans.services.TrancheService.TrancheRequest body, Authentication a) {
        return apiResponseUtil.getResponse(trancheService.request(id, body, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve and pay, or reject, a tranche", description = "By someone other than who asked; the loan must be current")
    @Permission(name = "Approve Loan Tranche", code = "APPROVE_LOAN_TRANCHE")
    @PostMapping("/tranches/{id}/decision")
    public ResponseEntity<?> decideTranche(@PathVariable UUID id, @RequestBody TrancheDecision body, Authentication a) {
        return apiResponseUtil.getResponse(trancheService.decide(id, Boolean.TRUE.equals(body.approve()), body.comment(), ctx(a)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
