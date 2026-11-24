package tz.com.microfinace.insurance.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.insurance.entities.InsurancePolicy;
import tz.com.microfinace.insurance.services.Insurance;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** Micro-insurance on loans (BP-45): insurers, covers, policies, premium remittance, claims, renewals. */
@Tag(name = "Insurance Controller", description = "Insurers and covers on loan products, policies and their registration, premium remittance, claims, renewals and lapses")
@RestController
@RequestMapping("/api/insurance")
@RequiredArgsConstructor
public class InsuranceController {
    private final Insurance service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record Decision(Boolean approve, BigDecimal amount, String insurerReference, String reason) {
    }

    @Operation(summary = "Insurers and covers")
    @Permission(name = "View Insurance Setup", code = "VIEW_INSURANCE_SETUP")
    @GetMapping("/setup")
    public ResponseEntity<?> setup(Authentication a) {
        return ok(service.setup(ctx(a)));
    }

    @Operation(summary = "Add an insurer", description = "Licence, API for policy registration (or batch), claims contact, branch")
    @Permission(name = "Add Insurer", code = "ADD_INSURER")
    @PostMapping("/insurers")
    public ResponseEntity<?> insurer(@RequestBody Insurance.InsurerRequest body, Authentication a) {
        return ok(service.addInsurer(body, ctx(a)));
    }

    @Operation(summary = "Attach cover to a loan product", description = "Insurer, kind of cover, the product's INSURANCE fee carrying the premium, term")
    @Permission(name = "Add Insurance Cover", code = "ADD_INSURANCE_COVER")
    @PostMapping("/covers")
    public ResponseEntity<?> cover(@RequestBody Insurance.CoverRequest body, Authentication a) {
        return ok(service.addCover(body, ctx(a)));
    }

    @Operation(summary = "End a cover", description = "New loans of the product no longer get it (e.g. to change insurer); existing policies run on")
    @Permission(name = "End Insurance Cover", code = "END_INSURANCE_COVER")
    @PostMapping("/covers/{id}/end")
    public ResponseEntity<?> endCover(@PathVariable UUID id, Authentication a) {
        return ok(service.endCover(id, ctx(a)));
    }

    @Operation(summary = "Policies", description = "Optionally by status, e.g. PENDING_REGISTRATION")
    @Permission(name = "View Insurance Policies", code = "VIEW_INSURANCE_POLICIES")
    @GetMapping("/policies")
    public ResponseEntity<?> policies(@RequestParam(required = false) InsurancePolicy.Status status, Authentication a) {
        return ok(service.policies(status, ctx(a)));
    }

    @Operation(summary = "Record the insurer's policy number", description = "For insurers that register by batch file")
    @Permission(name = "Record Policy Registration", code = "RECORD_POLICY_REGISTRATION")
    @PostMapping("/policies/{id}/registration")
    public ResponseEntity<?> register(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.recordRegistration(id, body.get("insurerPolicyNo"), ctx(a)));
    }

    @Operation(summary = "Registration batch for an insurer (CSV)")
    @Permission(name = "Export Policy Registrations", code = "EXPORT_POLICY_REGISTRATIONS")
    @GetMapping(value = "/insurers/{id}/registration-batch", produces = "text/csv")
    public ResponseEntity<String> batch(@PathVariable UUID id, Authentication a) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv")).body(service.registrationBatch(id, ctx(a)));
    }

    @Operation(summary = "Fixed-term cover due for renewal in 30 days")
    @Permission(name = "View Insurance Renewals", code = "VIEW_INSURANCE_RENEWALS")
    @GetMapping("/policies/renewals")
    public ResponseEntity<?> renewals(Authentication a) {
        return ok(service.renewalsDue(ctx(a)));
    }

    @Operation(summary = "Close cover past its end", description = "Credit cover expires; fixed-term cover not renewed lapses")
    @Permission(name = "Close Ended Policies", code = "CLOSE_ENDED_POLICIES")
    @PostMapping("/policies/close-ended")
    public ResponseEntity<?> closeEnded(Authentication a) {
        return ok(Map.of("closed", service.closeEnded(ctx(a))));
    }

    @Operation(summary = "Prepare a premium remittance to an insurer")
    @Permission(name = "Prepare Premium Remittance", code = "PREPARE_PREMIUM_REMITTANCE")
    @PostMapping("/insurers/{id}/remittances")
    public ResponseEntity<?> prepare(@PathVariable UUID id, Authentication a) {
        return ok(service.prepareRemittance(id, ctx(a)));
    }

    @Operation(summary = "Pay a premium remittance", description = "By someone other than the preparer: Dr premiums payable, Cr bank")
    @Permission(name = "Pay Premium Remittance", code = "PAY_PREMIUM_REMITTANCE")
    @PostMapping("/remittances/{id}/pay")
    public ResponseEntity<?> pay(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.payRemittance(id, body.get("bankReference"), ctx(a)));
    }

    @Operation(summary = "Claims")
    @Permission(name = "View Insurance Claims", code = "VIEW_INSURANCE_CLAIMS")
    @GetMapping("/claims")
    public ResponseEntity<?> claims(Authentication a) {
        return ok(service.claims(ctx(a)));
    }

    @Operation(summary = "File a claim", description = "Policy, kind, event date, what happened, documents, the beneficiary's account for any surplus")
    @Permission(name = "File Insurance Claim", code = "FILE_INSURANCE_CLAIM")
    @PostMapping("/claims")
    public ResponseEntity<?> file(@RequestBody Insurance.ClaimRequest body, Authentication a) {
        return ok(service.fileClaim(body, ctx(a)));
    }

    @Operation(summary = "Record the insurer's decision", description = "By someone other than who filed it; approved amount up to the sum insured")
    @Permission(name = "Record Claim Decision", code = "RECORD_CLAIM_DECISION")
    @PostMapping("/claims/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody Decision body, Authentication a) {
        return ok(service.decide(id, Boolean.TRUE.equals(body.approve()), body.amount(), body.insurerReference(), body.reason(), ctx(a)));
    }

    @Operation(summary = "Record the insurer's payout", description = "Applied to the loan first, the rest to the beneficiary's account")
    @Permission(name = "Record Claim Payout", code = "RECORD_CLAIM_PAYOUT")
    @PostMapping("/claims/{id}/payout")
    public ResponseEntity<?> payout(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.receivePayout(id, body.get("paymentReference"), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
