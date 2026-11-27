package tz.com.microfinace.reporting.controllers;

import tz.com.microfinace.auth.services.RequiresStepUp;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.reporting.entities.RegulatoryReturn;
import tz.com.microfinace.reporting.services.RegulatoryReporting;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** Regulatory calendar, returns and submissions (BP-40, FR-CMP-04). */
@Tag(name = "Regulatory Controller", description = "Regulatory calendar, return generation and validation, review, approval, export and submission")
@RestController
@RequestMapping("/api/regulatory")
@RequiredArgsConstructor
public class RegulatoryController {
    private final RegulatoryReporting service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "The returns the institution owes")
    @Permission(name = "View Regulatory Obligations", code = "VIEW_REGULATORY_OBLIGATIONS")
    @GetMapping("/obligations")
    public ResponseEntity<?> obligations(Authentication a) {
        return ok(service.obligations(ctx(a)));
    }

    @Operation(summary = "Set up the calendar from the country's templates", description = "Adds missing obligations; owner = the caller until changed")
    @Permission(name = "Set Up Regulatory Calendar", code = "SET_UP_REGULATORY_CALENDAR")
    @PostMapping("/obligations/seed")
    public ResponseEntity<?> seed(Authentication a) {
        return ok(service.seed(ctx(a)));
    }

    @Operation(summary = "Change an obligation", description = "Due days, owner, reminder days, active")
    @Permission(name = "Change Regulatory Obligation", code = "CHANGE_REGULATORY_OBLIGATION")
    @PutMapping("/obligations/{id}")
    public ResponseEntity<?> update(@PathVariable UUID id, @RequestBody RegulatoryReporting.ObligationRequest body, Authentication a) {
        return ok(service.updateObligation(id, body, ctx(a)));
    }

    @Operation(summary = "Regulatory calendar", description = "Returns due in the window (default three months either side) and any overdue")
    @Permission(name = "View Regulatory Calendar", code = "VIEW_REGULATORY_CALENDAR")
    @GetMapping("/calendar")
    public ResponseEntity<?> calendar(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication a) {
        return ok(service.calendar(from, to, ctx(a)));
    }

    @Operation(summary = "Returns")
    @Permission(name = "View Regulatory Returns", code = "VIEW_REGULATORY_RETURNS")
    @GetMapping("/returns")
    public ResponseEntity<?> returns(Authentication a) {
        return ok(service.returns(ctx(a)));
    }

    @Operation(summary = "Generate a return", description = "As at the period end (or today while it runs), validated; a submitted period needs a resubmission reason")
    @Permission(name = "Generate Regulatory Return", code = "GENERATE_REGULATORY_RETURN")
    @PostMapping("/returns")
    public ResponseEntity<?> generate(@RequestBody RegulatoryReporting.GenerateRequest body, Authentication a) {
        return ok(service.generate(body, ctx(a)));
    }

    @Operation(summary = "A return", description = "Data and validation results")
    @Permission(name = "View Regulatory Return", code = "VIEW_REGULATORY_RETURN")
    @GetMapping("/returns/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Clear an exception", description = "Explain a failed check")
    @Permission(name = "Clear Regulatory Exception", code = "CLEAR_REGULATORY_EXCEPTION")
    @PostMapping("/returns/{id}/clearances")
    public ResponseEntity<?> clear(@PathVariable UUID id, @RequestBody RegulatoryReporting.Clearance body, Authentication a) {
        return ok(service.clear(id, body, ctx(a)));
    }

    @Operation(summary = "Review (finance or compliance)", description = "Not by who generated it; exceptions cleared")
    @Permission(name = "Review Regulatory Return", code = "REVIEW_REGULATORY_RETURN")
    @PostMapping("/returns/{id}/review")
    public ResponseEntity<?> review(@PathVariable UUID id, @RequestBody(required = false) Map<String, String> body, Authentication a) {
        return ok(service.review(id, body == null ? null : body.get("comment"), ctx(a)));
    }

    @Operation(summary = "Approve (CEO or delegated officer)", description = "Not who generated or reviewed it; the period over")
    @Permission(name = "Approve Regulatory Return", code = "APPROVE_REGULATORY_RETURN")
    @PostMapping("/returns/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, Authentication a) {
        return ok(service.approve(id, ctx(a)));
    }

    @Operation(summary = "Export", description = "format XML (default), CSV or PDF")
    @RequiresStepUp
    @Permission(name = "Export Regulatory Return", code = "EXPORT_REGULATORY_RETURN")
    @GetMapping("/returns/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable UUID id, @RequestParam(required = false) RegulatoryReturn.Format format, Authentication a) {
        return file(service.export(id, format, ctx(a)));
    }

    @Operation(summary = "Record the submission", description = "Format, channel (PORTAL, API, EMAIL) and the regulator's reference; the file is archived")
    @Permission(name = "Submit Regulatory Return", code = "SUBMIT_REGULATORY_RETURN")
    @PostMapping("/returns/{id}/submit")
    public ResponseEntity<?> submit(@PathVariable UUID id, @RequestBody RegulatoryReporting.SubmitRequest body, Authentication a) {
        return ok(service.submit(id, body, ctx(a)));
    }

    @Operation(summary = "The file as submitted", description = "Byte for byte; its hash is checked")
    @Permission(name = "Download Submitted Return", code = "DOWNLOAD_SUBMITTED_RETURN")
    @GetMapping("/returns/{id}/submitted-file")
    public ResponseEntity<byte[]> submitted(@PathVariable UUID id, Authentication a) {
        return file(service.submittedFile(id, ctx(a)));
    }

    @Operation(summary = "Insider register", description = "Customers who are directors, managers, staff, shareholders or related parties")
    @Permission(name = "View Insiders", code = "VIEW_INSIDERS")
    @GetMapping("/insiders")
    public ResponseEntity<?> insiders(Authentication a) {
        return ok(service.insiders(ctx(a)));
    }

    @Operation(summary = "Register an insider")
    @Permission(name = "Register Insider", code = "REGISTER_INSIDER")
    @PostMapping("/insiders")
    public ResponseEntity<?> addInsider(@RequestBody RegulatoryReporting.InsiderRequest body, Authentication a) {
        return ok(service.addInsider(body, ctx(a)));
    }

    @Operation(summary = "End an insider relationship")
    @Permission(name = "End Insider", code = "END_INSIDER")
    @PostMapping("/insiders/{id}/end")
    public ResponseEntity<?> endInsider(@PathVariable UUID id, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
                                        Authentication a) {
        return ok(service.endInsider(id, toDate, ctx(a)));
    }

    private ResponseEntity<byte[]> file(RegulatoryReporting.Export e) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + e.fileName() + "\"")
                .contentType(MediaType.parseMediaType(e.contentType())).body(e.content());
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
