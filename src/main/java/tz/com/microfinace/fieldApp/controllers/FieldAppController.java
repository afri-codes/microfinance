package tz.com.microfinace.fieldApp.controllers;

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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import tz.com.microfinace.fieldApp.entities.FieldDevice;
import tz.com.microfinace.fieldApp.entities.FieldSettings;
import tz.com.microfinace.fieldApp.services.*;

/** The field officer app's API (BP-31, API spec section 4): devices, the day, visits, sync, cash handover; supervisors' queues. */
@Tag(name = "Field App Controller", description = "Device binding, check-in and route, visits, offline sync, cash in hand and handover, supervisor queues")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/field/v1")
public class FieldAppController {
    private final DeviceService deviceService;
    private final FieldService fieldService;
    private final SyncService syncService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record CheckInRequest(String deviceId, BigDecimal latitude, BigDecimal longitude) {
    }

    public record ReasonRequest(String reason, Boolean wipe) {
    }

    public record ReceiveRequest(BigDecimal counted) {
    }

    public record ReviewRequest(String decision, String comment) {
    }

    public record NoteRequest(String note) {
    }

    @Operation(summary = "Field app settings", description = "Cash-in-hand limit, offline expiry, fraud thresholds")
    @Permission(name = "View Field Settings", code = "VIEW_FIELD_SETTINGS")
    @GetMapping("/settings")
    public ResponseEntity<?> settings(Authentication a) {
        return ok(fieldService.settings(ctx(a).tenantId()));
    }

    @Operation(summary = "Update field app settings")
    @Permission(name = "Update Field Settings", code = "UPDATE_FIELD_SETTINGS")
    @PutMapping("/settings")
    public ResponseEntity<?> updateSettings(@RequestBody FieldSettings request, Authentication a) {
        return ok(fieldService.updateSettings(request, ctx(a)));
    }

    @Operation(summary = "Bind a device", description = "Pending until a supervisor approves it; receipts are numbered with its prefix")
    @Permission(name = "Register Field Device", code = "REGISTER_FIELD_DEVICE", exempted = true)
    @PostMapping("/devices/register")
    public ResponseEntity<?> register(@RequestBody DeviceService.RegisterRequest request, Authentication a) {
        return ok(deviceService.register(request, ctx(a)));
    }

    @Operation(summary = "Field devices")
    @Permission(name = "View Field Devices", code = "VIEW_FIELD_DEVICES")
    @GetMapping("/devices")
    public ResponseEntity<?> devices(@RequestParam(required = false) FieldDevice.Status status, Authentication a) {
        return ok(deviceService.list(status, ctx(a)));
    }

    @Operation(summary = "Approve a device", description = "A supervisor, not the officer")
    @Permission(name = "Approve Field Device", code = "APPROVE_FIELD_DEVICE")
    @PostMapping("/devices/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, Authentication a) {
        return ok(deviceService.approve(id, ctx(a)));
    }

    @Operation(summary = "Revoke a device, or order a remote wipe", description = "wipe=true: the app erases its local data at its next contact")
    @Permission(name = "Revoke Field Device", code = "REVOKE_FIELD_DEVICE")
    @PostMapping("/devices/{id}/revoke")
    public ResponseEntity<?> revoke(@PathVariable UUID id, @RequestBody ReasonRequest request, Authentication a) {
        return ok(deviceService.revoke(id, Boolean.TRUE.equals(request.wipe()), request.reason(), ctx(a)));
    }

    @Operation(summary = "The app confirms the wipe")
    @Permission(name = "Confirm Device Wipe", code = "CONFIRM_DEVICE_WIPE", exempted = true)
    @PostMapping("/devices/{deviceId}/wiped")
    public ResponseEntity<?> wiped(@PathVariable String deviceId, Authentication a) {
        return ok(deviceService.wiped(deviceId, ctx(a)));
    }

    @Operation(summary = "Start the day", description = "GPS check-in (attendance) from a bound device; returns the route plan")
    @Permission(name = "Field Check In", code = "FIELD_CHECK_IN")
    @PostMapping("/check-in")
    public ResponseEntity<?> checkIn(@RequestBody CheckInRequest request, Authentication a) {
        return ok(fieldService.checkIn(request.deviceId(), request.latitude(), request.longitude(), ctx(a)));
    }

    @Operation(summary = "Route plan", description = "Customers due or in arrears and groups meeting that day (FR-FLD-03)")
    @Permission(name = "View Route Plan", code = "VIEW_ROUTE_PLAN")
    @GetMapping("/routes/today")
    public ResponseEntity<?> route(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, Authentication a) {
        return ok(fieldService.route(date, ctx(a)));
    }

    @Operation(summary = "Visit check-in", description = "Geo-tagged; marks the stop on the route")
    @Permission(name = "Record Field Visit", code = "RECORD_FIELD_VISIT")
    @PostMapping("/visits")
    public ResponseEntity<?> visit(@RequestBody FieldService.VisitRequest request, Authentication a) {
        return ok(fieldService.checkInVisit(request, ctx(a)));
    }

    @Operation(summary = "Visit check-out", description = "Outcome, notes, photos")
    @Permission(name = "Record Field Visit Out", code = "RECORD_FIELD_VISIT_OUT")
    @PostMapping("/visits/{id}/check-out")
    public ResponseEntity<?> checkOut(@PathVariable UUID id, @RequestBody FieldService.VisitRequest request, Authentication a) {
        return ok(fieldService.checkOutVisit(id, request, ctx(a)));
    }

    @Operation(summary = "Sync down", description = "The officer's portfolio; since=the last token for a delta; expiresAt for the local copy")
    @Permission(name = "Field Sync Download", code = "FIELD_SYNC_DOWNLOAD")
    @GetMapping("/sync/download")
    public ResponseEntity<?> download(@RequestParam String deviceId, @RequestParam(required = false) String since, Authentication a) {
        return ok(syncService.download(deviceId, since, ctx(a)));
    }

    @Operation(summary = "Sync up", description = "An ordered batch of offline operations; each applied once per clientId; conflicts to the supervisor")
    @Permission(name = "Field Sync Upload", code = "FIELD_SYNC_UPLOAD")
    @PostMapping("/sync/upload")
    public ResponseEntity<?> upload(@RequestBody SyncService.UploadRequest request, Authentication a) {
        return ok(syncService.upload(request, ctx(a)));
    }

    @Operation(summary = "Sync status", description = "Device status (and wipe), last sync, conflicts pending, data expiry")
    @Permission(name = "Field Sync Status", code = "FIELD_SYNC_STATUS")
    @GetMapping("/sync/status")
    public ResponseEntity<?> status(@RequestParam String deviceId, Authentication a) {
        return ok(syncService.status(deviceId, ctx(a)));
    }

    @Operation(summary = "Cash in hand", description = "What the officer holds against the limit")
    @Permission(name = "View Field Cash", code = "VIEW_FIELD_CASH")
    @GetMapping("/cash")
    public ResponseEntity<?> cash(@RequestParam(required = false) UUID officerId, Authentication a) {
        return ok(fieldService.position(officerId, ctx(a)));
    }

    @Operation(summary = "Hand over the day's collections", description = "To a teller (CASH) or a bank or mobile money deposit")
    @Permission(name = "Field Cash Handover", code = "FIELD_CASH_HANDOVER")
    @PostMapping("/collections/handover")
    public ResponseEntity<?> handover(@RequestBody FieldService.HandoverRequest request, Authentication a) {
        return ok(fieldService.handover(request, ctx(a)));
    }

    @Operation(summary = "Handovers to receive or review")
    @Permission(name = "View Field Handovers", code = "VIEW_FIELD_HANDOVERS")
    @GetMapping("/collections/handovers")
    public ResponseEntity<?> handovers(Authentication a) {
        return ok(fieldService.handovers(ctx(a)));
    }

    @Operation(summary = "Receive a handover", description = "The teller's count against the officer's collections; a difference goes to the supervisor")
    @Permission(name = "Receive Field Handover", code = "RECEIVE_FIELD_HANDOVER")
    @PostMapping("/collections/handovers/{id}/receive")
    public ResponseEntity<?> receive(@PathVariable UUID id, @RequestBody ReceiveRequest request, Authentication a) {
        return ok(fieldService.receive(id, request.counted(), ctx(a)));
    }

    @Operation(summary = "Decide on a handover difference", description = "CHARGE_SHORTAGE, INVESTIGATE or ACCEPT_OVERAGE")
    @Permission(name = "Review Field Handover", code = "REVIEW_FIELD_HANDOVER")
    @PostMapping("/collections/handovers/{id}/review")
    public ResponseEntity<?> review(@PathVariable UUID id, @RequestBody ReviewRequest request, Authentication a) {
        return ok(fieldService.review(id, request.decision(), request.comment(), ctx(a)));
    }

    @Operation(summary = "Sync conflicts", description = "The supervisor's queue")
    @Permission(name = "View Sync Conflicts", code = "VIEW_SYNC_CONFLICTS")
    @GetMapping("/conflicts")
    public ResponseEntity<?> conflicts(Authentication a) {
        return ok(syncService.conflicts(ctx(a)));
    }

    @Operation(summary = "Resolve a conflict", description = "Disputed collection: APPLY_TO_LOAN, APPLY_TO_SAVINGS or REFUND; others: CLOSE")
    @Permission(name = "Resolve Sync Conflict", code = "RESOLVE_SYNC_CONFLICT")
    @PostMapping("/conflicts/{id}/resolve")
    public ResponseEntity<?> resolve(@PathVariable UUID id, @RequestBody SyncService.Resolution request, Authentication a) {
        return ok(syncService.resolve(id, request, ctx(a)));
    }

    @Operation(summary = "Field alerts", description = "Cash over the limit, collections at one point or far from the client, missed visits")
    @Permission(name = "View Field Alerts", code = "VIEW_FIELD_ALERTS")
    @GetMapping("/alerts")
    public ResponseEntity<?> alerts(Authentication a) {
        return ok(fieldService.alerts(ctx(a)));
    }

    @Operation(summary = "Close a field alert", description = "With what was found; not by the officer concerned")
    @Permission(name = "Close Field Alert", code = "CLOSE_FIELD_ALERT")
    @PostMapping("/alerts/{id}/close")
    public ResponseEntity<?> closeAlert(@PathVariable UUID id, @RequestBody NoteRequest request, Authentication a) {
        return ok(fieldService.closeAlert(id, request.note(), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
