package tz.com.microfinace.privacy.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.privacy.dto.DsrDtos.*;
import tz.com.microfinace.privacy.dto.TransferDtos.ApproveDto;
import tz.com.microfinace.privacy.dto.TransferDtos.CheckDto;
import tz.com.microfinace.privacy.dto.TransferDtos.TransferRequestDto;
import tz.com.microfinace.privacy.entities.DsrStatus;
import tz.com.microfinace.privacy.entities.LegalHold;
import tz.com.microfinace.privacy.entities.RecordType;
import tz.com.microfinace.privacy.services.ConsentService;
import tz.com.microfinace.privacy.services.DsrService;
import tz.com.microfinace.privacy.services.RetentionService;
import tz.com.microfinace.privacy.services.TransferService;

import java.util.Map;
import java.util.UUID;

/** Data subject requests, retention and legal holds, and the cross-border transfer register (BP-49 to BP-51). */
@Tag(name = "Privacy Controller", description = "Data subject requests, retention rules, legal holds, purges, cross-border transfer register")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/privacy")
public class PrivacyController {
    private final DsrService dsrService;
    private final RetentionService retentionService;
    private final TransferService transferService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    // ---------------------------------------------------------------- data subject requests

    @Operation(summary = "Log a data subject request", description = "Access, portability, correction, erasure, objection, decision review; deadline set")
    @Permission(name = "Log Data Subject Request", code = "LOG_DATA_SUBJECT_REQUEST")
    @PostMapping("/requests")
    public ResponseEntity<?> create(@Valid @RequestBody CreateRequest request, Authentication a) {
        return apiResponseUtil.getResponse(dsrService.create(request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Data subject requests")
    @Permission(name = "View Data Subject Requests", code = "VIEW_DATA_SUBJECT_REQUESTS")
    @GetMapping("/requests")
    public ResponseEntity<?> search(@RequestParam(required = false) DsrStatus status, @RequestParam(required = false) UUID customerId,
                                    @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size, Authentication a) {
        return apiResponseUtil.getResponse(dsrService.search(status, customerId, PageRequest.of(page, Math.min(size, 200)), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Requests past their deadline")
    @Permission(name = "View Overdue Data Subject Requests", code = "VIEW_OVERDUE_DATA_SUBJECT_REQUESTS")
    @GetMapping("/requests/overdue")
    public ResponseEntity<?> overdue(Authentication a) {
        return apiResponseUtil.getResponse(dsrService.overdue(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Verify the requester's identity", description = "Record how (e.g. OTP to phone on file + national ID seen)")
    @Permission(name = "Verify Data Subject Request", code = "VERIFY_DATA_SUBJECT_REQUEST")
    @PostMapping("/requests/{id}/verify")
    public ResponseEntity<?> verify(@PathVariable UUID id, @Valid @RequestBody VerifyRequest request, Authentication a) {
        return apiResponseUtil.getResponse(dsrService.verify(id, request.method(), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Fulfil", description = "Export, withdraw consents, erase where allowed (else PARTIAL with reasons), or record a correction/review")
    @Permission(name = "Fulfil Data Subject Request", code = "FULFIL_DATA_SUBJECT_REQUEST")
    @PostMapping("/requests/{id}/fulfil")
    public ResponseEntity<?> fulfil(@PathVariable UUID id, @Valid @RequestBody(required = false) FulfilRequest request, Authentication a) {
        return apiResponseUtil.getResponse(dsrService.fulfil(id, request == null ? null : request.note(), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject", description = "E.g. identity could not be verified")
    @Permission(name = "Reject Data Subject Request", code = "REJECT_DATA_SUBJECT_REQUEST")
    @PostMapping("/requests/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest request, Authentication a) {
        return apiResponseUtil.getResponse(dsrService.reject(id, request.reason(), ctx(a)), ResponseEnum.SUCCESS);
    }

    // ---------------------------------------------------------------- retention and holds

    @Operation(summary = "Retention rules", description = "Country pack defaults and the institution's own (longer) periods")
    @Permission(name = "View Retention Rules", code = "VIEW_RETENTION_RULES")
    @GetMapping("/retention-rules")
    public ResponseEntity<?> rules(Authentication a) {
        return apiResponseUtil.getResponse(retentionService.rules(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Set a retention period")
    @Permission(name = "Set Retention Rule", code = "SET_RETENTION_RULE")
    @PutMapping("/retention-rules/{recordType}")
    public ResponseEntity<?> setRule(@PathVariable RecordType recordType, @RequestBody Map<String, Object> body, Authentication a) {
        int months = ((Number) body.get("periodMonths")).intValue();
        return apiResponseUtil.getResponse(retentionService.setRule(recordType, months, (String) body.get("legalReference"), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Erasure check", description = "Whether a customer's data may be erased now, and if not why")
    @Permission(name = "Check Erasure", code = "CHECK_ERASURE")
    @GetMapping("/customers/{customerId}/erasure-check")
    public ResponseEntity<?> assess(@PathVariable UUID customerId, Authentication a) {
        AuthContext c = ctx(a);
        return apiResponseUtil.getResponse(retentionService.assess(ConsentService.requireTenant(c), customerId),
                ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Place a legal hold", description = "Stops erasure and purge of a customer (or the whole institution)")
    @Permission(name = "Place Legal Hold", code = "PLACE_LEGAL_HOLD")
    @PostMapping("/legal-holds")
    public ResponseEntity<?> placeHold(@RequestBody Map<String, String> body, Authentication a) {
        LegalHold.Scope scope = LegalHold.Scope.valueOf(body.getOrDefault("scope", "CUSTOMER"));
        UUID customerId = body.get("customerId") == null ? null : UUID.fromString(body.get("customerId"));
        return apiResponseUtil.getResponse(retentionService.placeHold(scope, customerId, body.get("reason"), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Active legal holds")
    @Permission(name = "View Legal Holds", code = "VIEW_LEGAL_HOLDS")
    @GetMapping("/legal-holds")
    public ResponseEntity<?> holds(Authentication a) {
        return apiResponseUtil.getResponse(retentionService.activeHolds(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Release a legal hold", description = "By someone other than whoever placed it")
    @Permission(name = "Release Legal Hold", code = "RELEASE_LEGAL_HOLD")
    @PostMapping("/legal-holds/{id}/release")
    public ResponseEntity<?> releaseHold(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return apiResponseUtil.getResponse(retentionService.releaseHold(id, body.get("reason"), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Run the retention purge", description = "dryRun=true reports without changing anything; also runs monthly")
    @Permission(name = "Run Retention Purge", code = "RUN_RETENTION_PURGE")
    @PostMapping("/purges")
    public ResponseEntity<?> purge(@RequestParam(defaultValue = "true") boolean dryRun, Authentication a) {
        AuthContext c = ctx(a);
        return apiResponseUtil.getResponse(retentionService.purge(ConsentService.requireTenant(c), dryRun, c.userId()),
                ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Purge reports")
    @Permission(name = "View Purge Runs", code = "VIEW_PURGE_RUNS")
    @GetMapping("/purges")
    public ResponseEntity<?> purges(Authentication a) {
        return apiResponseUtil.getResponse(retentionService.purgeRuns(ctx(a)), ResponseEnum.SUCCESS);
    }

    // ---------------------------------------------------------------- transfers

    @Operation(summary = "Request a cross-border transfer", description = "Data, recipient, country, purpose; blocked until the DPO approves")
    @Permission(name = "Request Data Transfer", code = "REQUEST_DATA_TRANSFER")
    @PostMapping("/transfers")
    public ResponseEntity<?> requestTransfer(@Valid @RequestBody TransferRequestDto request, Authentication a) {
        return apiResponseUtil.getResponse(transferService.request(request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Transfer register")
    @Permission(name = "View Transfer Register", code = "VIEW_TRANSFER_REGISTER")
    @GetMapping("/transfers")
    public ResponseEntity<?> register(Authentication a) {
        return apiResponseUtil.getResponse(transferService.register(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve a transfer (DPO)", description = "With conditions, permit reference and expiry; not by the requester")
    @Permission(name = "Approve Data Transfer", code = "APPROVE_DATA_TRANSFER")
    @PostMapping("/transfers/{id}/approve")
    public ResponseEntity<?> approveTransfer(@PathVariable UUID id, @Valid @RequestBody ApproveDto request, Authentication a) {
        return apiResponseUtil.getResponse(transferService.decide(id, true, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a transfer (DPO)")
    @Permission(name = "Reject Data Transfer", code = "REJECT_DATA_TRANSFER")
    @PostMapping("/transfers/{id}/reject")
    public ResponseEntity<?> rejectTransfer(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(transferService.decide(id, false, null, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Revoke an approved transfer")
    @Permission(name = "Revoke Data Transfer", code = "REVOKE_DATA_TRANSFER")
    @PostMapping("/transfers/{id}/revoke")
    public ResponseEntity<?> revokeTransfer(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(transferService.revoke(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Check a transfer", description = "What an integration's call to the gate would do now; a passing check is logged as a transfer")
    @Permission(name = "Check Data Transfer", code = "CHECK_DATA_TRANSFER")
    @PostMapping("/transfers/check")
    public ResponseEntity<?> check(@Valid @RequestBody CheckDto request, Authentication a) {
        AuthContext c = ctx(a);
        transferService.allow(ConsentService.requireTenant(c), request.recipientCode(), request.countryCode(), 0,
                "manual check by " + c.userId());
        return apiResponseUtil.getResponse(Map.of("allowed", true), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
