package tz.com.microfinace.crm.controllers;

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
import tz.com.microfinace.crm.entities.Lead;
import tz.com.microfinace.crm.services.Leads;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** Leads to customers (BP-06). */
@Tag(name = "Lead Controller", description = "Capture leads, duplicate check, assignment, qualification, conversion, conversion KPIs")
@RestController
@RequestMapping("/api/leads")
@RequiredArgsConstructor
public class LeadController {
    private final Leads service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Leads", description = "Optionally by status, or only mine")
    @Permission(name = "View Leads", code = "VIEW_LEADS")
    @GetMapping
    public ResponseEntity<?> leads(@RequestParam(required = false) Lead.Status status, @RequestParam(required = false) Boolean mine, Authentication a) {
        return ok(service.leads(status, mine, ctx(a)));
    }

    @Operation(summary = "Capture a lead", description = "Checked against customers and open leads; assigned to the branch's least busy loan officer; acknowledged by SMS")
    @Permission(name = "Capture Lead", code = "CAPTURE_LEAD")
    @PostMapping
    public ResponseEntity<?> capture(@RequestBody Leads.LeadRequest body, Authentication a) {
        return ok(service.capture(body, ctx(a)));
    }

    @Operation(summary = "Reassign a lead")
    @Permission(name = "Assign Lead", code = "ASSIGN_LEAD")
    @PostMapping("/{id}/assign")
    public ResponseEntity<?> assign(@PathVariable UUID id, @RequestBody Map<String, UUID> body, Authentication a) {
        return ok(service.assign(id, body.get("officerId"), ctx(a)));
    }

    @Operation(summary = "Record contact")
    @Permission(name = "Contact Lead", code = "CONTACT_LEAD")
    @PostMapping("/{id}/contacted")
    public ResponseEntity<?> contacted(@PathVariable UUID id, @RequestBody(required = false) Map<String, String> body, Authentication a) {
        return ok(service.contacted(id, body == null ? null : body.get("note"), ctx(a)));
    }

    @Operation(summary = "Qualify or disqualify", description = "Needs, rough income, eligibility pre-check; a reason when disqualified")
    @Permission(name = "Qualify Lead", code = "QUALIFY_LEAD")
    @PostMapping("/{id}/qualification")
    public ResponseEntity<?> qualify(@PathVariable UUID id, @RequestBody Leads.Qualification body, Authentication a) {
        return ok(service.qualify(id, body, ctx(a)));
    }

    @Operation(summary = "Convert to the onboarded customer", description = "The customer must have the lead's phone; the referrer stays linked")
    @Permission(name = "Convert Lead", code = "CONVERT_LEAD")
    @PostMapping("/{id}/conversion")
    public ResponseEntity<?> convert(@PathVariable UUID id, @RequestBody Map<String, UUID> body, Authentication a) {
        return ok(service.convert(id, body.get("customerId"), ctx(a)));
    }

    @Operation(summary = "Conversion KPIs", description = "Overall, by source and campaign; referrals converted; disqualification reasons")
    @Permission(name = "View Lead KPIs", code = "VIEW_LEAD_KPIS")
    @GetMapping("/kpis")
    public ResponseEntity<?> kpis(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication a) {
        return ok(service.kpis(from, to, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
