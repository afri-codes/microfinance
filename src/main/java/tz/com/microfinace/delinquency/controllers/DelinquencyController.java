package tz.com.microfinace.delinquency.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.delinquency.entities.Bucket;
import tz.com.microfinace.delinquency.services.DelinquencyService;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.services.LoanWriteOffService;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** Collections and recovery (BP-27, BP-28, BP-30; API /delinquency, /loans/{id}/write-off-requests; W-40, W-41). */
@Tag(name = "Delinquency Controller", description = "Collections queue and cases, contacts, promises, letters, guarantors, savings offset, write-off and recovery")
@RestController
@RequiredArgsConstructor
public class DelinquencyController {
    private final DelinquencyService service;
    private final LoanWriteOffService writeOffService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Collections settings", description = "Contact hours and caps, promise grace, letter interval, bucket owners")
    @Permission(name = "View Collection Settings", code = "VIEW_COLLECTION_SETTINGS")
    @GetMapping("/api/delinquency/settings")
    public ResponseEntity<?> settings(Authentication a) {
        return ok(service.settings(ctx(a)));
    }

    @Operation(summary = "Update collections settings")
    @Permission(name = "Update Collection Settings", code = "UPDATE_COLLECTION_SETTINGS")
    @PutMapping("/api/delinquency/settings")
    public ResponseEntity<?> updateSettings(@RequestBody DelinquencyService.SettingsDto request, Authentication a) {
        return ok(service.updateSettings(request, ctx(a)));
    }

    @Operation(summary = "Collections queue", description = "Open cases by priority; filter by bucket, collector or branch")
    @Permission(name = "View Collections Queue", code = "VIEW_COLLECTIONS_QUEUE")
    @GetMapping("/api/delinquency/queue")
    public ResponseEntity<?> queue(@RequestParam(required = false) Bucket bucket, @RequestParam(required = false) UUID assignedTo,
                                   @RequestParam(required = false) UUID branchId, Authentication a) {
        return ok(service.queue(bucket, assignedTo, branchId, ctx(a)));
    }

    @Operation(summary = "Bucket tiles", description = "Open cases and amounts per DPD bucket")
    @Permission(name = "View Collection Buckets", code = "VIEW_COLLECTION_BUCKETS")
    @GetMapping("/api/delinquency/buckets")
    public ResponseEntity<?> buckets(Authentication a) {
        return ok(service.tiles(ctx(a)));
    }

    @Operation(summary = "A case", description = "Contacts, promises, offsets, guarantors and the contact window")
    @Permission(name = "View Delinquency Case", code = "VIEW_DELINQUENCY_CASE")
    @GetMapping("/api/delinquency/cases/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Assign cases", description = "To a collector")
    @Permission(name = "Assign Delinquency Cases", code = "ASSIGN_DELINQUENCY_CASES")
    @PostMapping("/api/delinquency/cases/assign")
    public ResponseEntity<?> assign(@RequestBody DelinquencyService.AssignRequest request, Authentication a) {
        return ok(service.assign(request, ctx(a)));
    }

    @Operation(summary = "Record a contact", description = "CALL, VISIT (with GPS), SMS or NOTE with its outcome; within contact hours and caps")
    @Permission(name = "Record Collection Action", code = "RECORD_COLLECTION_ACTION")
    @PostMapping("/api/delinquency/cases/{id}/actions")
    public ResponseEntity<?> act(@PathVariable UUID id, @RequestBody DelinquencyService.ActionRequest request, Authentication a) {
        return ok(service.act(id, request, ctx(a)));
    }

    @Operation(summary = "Promise to pay", description = "Amount and date within 30 days; checked every night")
    @Permission(name = "Record Promise To Pay", code = "RECORD_PROMISE_TO_PAY")
    @PostMapping("/api/delinquency/cases/{id}/promises")
    public ResponseEntity<?> promise(@PathVariable UUID id, @RequestBody DelinquencyService.PromiseRequest request, Authentication a) {
        return ok(service.promise(id, request, ctx(a)));
    }

    @Operation(summary = "Send the next demand letter", description = "1, 2, then final, spaced by the letter interval")
    @Permission(name = "Send Demand Letter", code = "SEND_DEMAND_LETTER")
    @PostMapping("/api/delinquency/cases/{id}/letters")
    public ResponseEntity<?> letter(@PathVariable UUID id, Authentication a) {
        return ok(service.letter(id, ctx(a)));
    }

    @Operation(summary = "Notify the guarantors")
    @Permission(name = "Notify Guarantors", code = "NOTIFY_GUARANTORS")
    @PostMapping("/api/delinquency/cases/{id}/guarantor-notices")
    public ResponseEntity<?> guarantors(@PathVariable UUID id, Authentication a) {
        return ok(service.notifyGuarantors(id, ctx(a)));
    }

    @Operation(summary = "Request a savings offset", description = "The borrower's savings against the arrears; someone else approves")
    @Permission(name = "Request Savings Offset", code = "REQUEST_SAVINGS_OFFSET")
    @PostMapping("/api/delinquency/cases/{id}/offsets")
    public ResponseEntity<?> requestOffset(@PathVariable UUID id, @RequestBody DelinquencyService.OffsetRequest request, Authentication a) {
        return ok(service.requestOffset(id, request, ctx(a)));
    }

    @Operation(summary = "Offsets waiting for approval")
    @Permission(name = "View Pending Offsets", code = "VIEW_PENDING_OFFSETS")
    @GetMapping("/api/delinquency/offsets/pending")
    public ResponseEntity<?> pendingOffsets(Authentication a) {
        return ok(service.pendingOffsets(ctx(a)));
    }

    @Operation(summary = "Approve or refuse an offset", description = "Approved: savings debited and loan repaid together")
    @Permission(name = "Decide Savings Offset", code = "DECIDE_SAVINGS_OFFSET")
    @PostMapping("/api/delinquency/offsets/{id}/decision")
    public ResponseEntity<?> decideOffset(@PathVariable UUID id, @RequestBody Map<String, Object> request, Authentication a) {
        return ok(service.decideOffset(id, Boolean.TRUE.equals(request.get("approve")), (String) request.get("comment"), ctx(a)));
    }

    @Operation(summary = "Collections KPIs", description = "Cure and roll rates by first bucket, promise-kept rate, recovery per collector")
    @Permission(name = "View Collections Metrics", code = "VIEW_COLLECTIONS_METRICS")
    @GetMapping("/api/delinquency/metrics")
    public ResponseEntity<?> metrics(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication a) {
        return ok(service.metrics(from, to, ctx(a)));
    }

    // ---------------------------------------------------------------- write-off (BP-30)

    @Operation(summary = "Write-off candidates", description = "Active loans at or past the write-off days (default 180)")
    @Permission(name = "View Write-Off Candidates", code = "VIEW_WRITE_OFF_CANDIDATES")
    @GetMapping("/api/loans/write-off-candidates")
    public ResponseEntity<?> candidates(@RequestParam(required = false) Integer minDpd, Authentication a) {
        return ok(writeOffService.candidates(minDpd, ctx(a)));
    }

    @Operation(summary = "Recommend a write-off", description = "With the reason and the recovery history")
    @Permission(name = "Recommend Write-Off", code = "RECOMMEND_WRITE_OFF")
    @PostMapping("/api/loans/{id}/write-off-requests")
    public ResponseEntity<?> recommend(@PathVariable UUID id, @RequestBody LoanWriteOffService.WriteOffRequest request, Authentication a) {
        return ok(writeOffService.recommend(id, request, ctx(a)));
    }

    @Operation(summary = "Write-offs waiting for approval")
    @Permission(name = "View Pending Write-Offs", code = "VIEW_PENDING_WRITE_OFFS")
    @GetMapping("/api/loans/write-off-requests/pending")
    public ResponseEntity<?> pendingWriteOffs(Authentication a) {
        return ok(writeOffService.pending(ctx(a)));
    }

    @Operation(summary = "Approve a write-off", description = "One approval each; larger amounts need two or three distinct approvers")
    @Permission(name = "Approve Write-Off", code = "APPROVE_WRITE_OFF")
    @PostMapping("/api/loans/write-off-requests/{id}/approve")
    public ResponseEntity<?> approveWriteOff(@PathVariable UUID id, @RequestBody(required = false) Map<String, String> request, Authentication a) {
        return ok(writeOffService.approve(id, request == null ? null : request.get("comment"), ctx(a)));
    }

    @Operation(summary = "Reject a write-off")
    @Permission(name = "Reject Write-Off", code = "REJECT_WRITE_OFF")
    @PostMapping("/api/loans/write-off-requests/{id}/reject")
    public ResponseEntity<?> rejectWriteOff(@PathVariable UUID id, @RequestBody Map<String, String> request, Authentication a) {
        return ok(writeOffService.reject(id, request.get("reason"), ctx(a)));
    }

    @Operation(summary = "Record a recovery", description = "Money received on a written-off loan: recovery income")
    @Permission(name = "Record Loan Recovery", code = "RECORD_LOAN_RECOVERY")
    @PostMapping("/api/loans/{id}/recoveries")
    public ResponseEntity<?> recover(@PathVariable UUID id, @RequestBody RepaymentRequest request, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                     Authentication a) {
        return ok(writeOffService.recover(id, request, key, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
