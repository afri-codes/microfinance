package tz.com.microfinace.billing.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.billing.services.Billing;

import java.time.LocalDate;
import java.util.UUID;

/** Subscription billing (BP-02): the institution's own plan, usage, standing and invoices; platform billing administration. */
@Tag(name = "Billing Controller", description = "Plan limits and usage, trial, invoices, read-only standing")
@RestController
@RequiredArgsConstructor
public class BillingController {
    private final Billing service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record Terms(LocalDate trialEndsOn, Integer graceDays, String billingEmail) {
    }

    public record VoidRequest(String reason) {
    }

    public record VoidDecision(Boolean approve) {
    }

    @Operation(summary = "Our subscription", description = "Plan, limits and usage, standing, usage history and invoices")
    @Permission(name = "View Subscription", code = "VIEW_SUBSCRIPTION")
    @GetMapping("/api/billing/account")
    public ResponseEntity<?> mine(Authentication a) {
        AuthContext ctx = ctx(a);
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ok(service.account(ctx.tenantId()));
    }

    @Operation(summary = "An institution's subscription")
    @Permission(name = "View Tenant Billing", code = "VIEW_TENANT_BILLING")
    @GetMapping("/api/platform/billing/tenants/{tenantId}")
    public ResponseEntity<?> tenant(@PathVariable UUID tenantId, Authentication a) {
        ctx(a);
        return ok(service.account(tenantId));
    }

    @Operation(summary = "Convert a trial", description = "The institution signed up: it is invoiced from this month")
    @Permission(name = "Convert Tenant Trial", code = "CONVERT_TENANT_TRIAL")
    @PostMapping("/api/platform/billing/tenants/{tenantId}/convert")
    public ResponseEntity<?> convert(@PathVariable UUID tenantId, Authentication a) {
        return ok(service.convert(tenantId, ctx(a)));
    }

    @Operation(summary = "Billing terms", description = "Trial end (unconverted only), grace days, billing e-mail")
    @Permission(name = "Manage Tenant Billing", code = "MANAGE_TENANT_BILLING")
    @PutMapping("/api/platform/billing/tenants/{tenantId}")
    public ResponseEntity<?> terms(@PathVariable UUID tenantId, @RequestBody Terms body, Authentication a) {
        return ok(service.terms(tenantId, body.trialEndsOn(), body.graceDays(), body.billingEmail(), ctx(a)));
    }

    @Operation(summary = "Bill a month", description = "Usage of every active institution and invoices for subscribed ones; months already invoiced are skipped")
    @Permission(name = "Run Billing", code = "RUN_BILLING")
    @PostMapping("/api/platform/billing/runs/{period}")
    public ResponseEntity<?> run(@PathVariable String period, Authentication a) {
        return ok(service.run(period, ctx(a)));
    }

    @Operation(summary = "Open invoices", description = "Issued or waiting for a void decision, oldest due first")
    @Permission(name = "View Subscription Invoices", code = "VIEW_SUBSCRIPTION_INVOICES")
    @GetMapping("/api/platform/billing/invoices")
    public ResponseEntity<?> invoices(Authentication a) {
        return ok(service.openInvoices(ctx(a)));
    }

    @Operation(summary = "Record a payment")
    @Permission(name = "Record Subscription Payment", code = "RECORD_SUBSCRIPTION_PAYMENT")
    @PostMapping("/api/platform/billing/invoices/{id}/payment")
    public ResponseEntity<?> pay(@PathVariable UUID id, @RequestBody Billing.Payment body, Authentication a) {
        return ok(service.recordPayment(id, body, ctx(a)));
    }

    @Operation(summary = "Ask to void an invoice")
    @Permission(name = "Request Invoice Void", code = "REQUEST_INVOICE_VOID")
    @PostMapping("/api/platform/billing/invoices/{id}/void")
    public ResponseEntity<?> requestVoid(@PathVariable UUID id, @RequestBody VoidRequest body, Authentication a) {
        return ok(service.requestVoid(id, body == null ? null : body.reason(), ctx(a)));
    }

    @Operation(summary = "Approve or refuse a void", description = "By someone other than who asked")
    @Permission(name = "Approve Invoice Void", code = "APPROVE_INVOICE_VOID")
    @PostMapping("/api/platform/billing/invoices/{id}/void/decision")
    public ResponseEntity<?> decideVoid(@PathVariable UUID id, @RequestBody VoidDecision body, Authentication a) {
        return ok(service.decideVoid(id, Boolean.TRUE.equals(body.approve()), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    public record PlanChange(String planCode) {
    }

    @Operation(summary = "An invoice as PDF", description = "Our own invoices; platform staff any")
    @Permission(name = "Download Subscription Invoice", code = "DOWNLOAD_SUBSCRIPTION_INVOICE")
    @GetMapping(value = "/api/billing/invoices/{id}/pdf", produces = "application/pdf")
    public ResponseEntity<byte[]> invoicePdf(@PathVariable UUID id, Authentication a) {
        return ResponseEntity.ok().header("Content-Disposition", "inline; filename=\"invoice-" + id + ".pdf\"").body(service.invoicePdf(id, ctx(a)));
    }

    @Operation(summary = "Change our plan", description = "An upgrade applies at once; a downgrade from next month, if usage fits the smaller plan (BP-02 step 4)")
    @Permission(name = "Change Subscription Plan", code = "CHANGE_SUBSCRIPTION_PLAN")
    @PostMapping("/api/billing/plan")
    public ResponseEntity<?> changeMyPlan(@RequestBody PlanChange body, Authentication a) {
        AuthContext ctx = ctx(a);
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ok(service.changePlan(ctx.tenantId(), body.planCode(), ctx));
    }

    @Operation(summary = "Change an institution's plan")
    @Permission(name = "Change Tenant Plan", code = "CHANGE_TENANT_PLAN")
    @PostMapping("/api/platform/billing/tenants/{tenantId}/plan")
    public ResponseEntity<?> changePlan(@PathVariable UUID tenantId, @RequestBody PlanChange body, Authentication a) {
        return ok(service.changePlan(tenantId, body.planCode(), ctx(a)));
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
