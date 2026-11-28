package tz.com.microfinace.support.controllers;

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
import tz.com.microfinace.selfService.entities.Complaint;
import tz.com.microfinace.selfService.entities.CustomerCredential;
import tz.com.microfinace.selfService.services.CustomerAuthService;
import tz.com.microfinace.support.services.ServiceDesk;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Complaints, disputes and the service desk (BP-43) for staff, and the customer's answer to a resolution. */
@Tag(name = "Service Desk Controller", description = "Log complaints and regulator referrals, triage, investigate, refunds and waivers, close with root cause, analytics")
@RestController
@RequiredArgsConstructor
public class ServiceDeskController {
    private final ServiceDesk service;
    private final tz.com.microfinace.support.services.FaqAssistant faqAssistant;
    private final CustomerAuthService customerAuth;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record Triage(Complaint.Severity severity, String team, UUID assignee) {
    }

    public record Note(String note, List<UUID> fileIds) {
    }

    public record Text(String text) {
    }

    public record Close(Complaint.RootCause rootCause, String response) {
    }

    public record Approve(Boolean approve) {
    }

    public record CustomerAnswer(Boolean accept, String reason) {
    }

    @Operation(summary = "Open complaints by due date", description = "Optionally only regulator and ombudsman referrals")
    @Permission(name = "View Service Desk Queue", code = "VIEW_SERVICE_DESK_QUEUE")
    @GetMapping("/api/service-desk/complaints")
    public ResponseEntity<?> queue(@RequestParam(required = false) Boolean regulatorOnly, Authentication a) {
        return ok(service.queue(regulatorOnly, ctx(a)));
    }

    @Operation(summary = "A complaint", description = "Notes, refunds and waivers, whether it is past its SLA")
    @Permission(name = "View Service Desk Complaint", code = "VIEW_SERVICE_DESK_COMPLAINT")
    @GetMapping("/api/service-desk/complaints/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Log a complaint", description = "Any channel or a regulator/ombudsman referral; a disputed instalment stops drawing penalties")
    @Permission(name = "Log Complaint", code = "LOG_COMPLAINT")
    @PostMapping("/api/service-desk/complaints")
    public ResponseEntity<?> log(@RequestBody ServiceDesk.LogRequest body, Authentication a) {
        return ok(service.log(body, ctx(a)));
    }

    @Operation(summary = "Triage", description = "Severity (sets the SLA), team, assignee")
    @Permission(name = "Triage Complaint", code = "TRIAGE_COMPLAINT")
    @PostMapping("/api/service-desk/complaints/{id}/triage")
    public ResponseEntity<?> triage(@PathVariable UUID id, @RequestBody Triage body, Authentication a) {
        return ok(service.triage(id, body.severity(), body.team(), body.assignee(), ctx(a)));
    }

    @Operation(summary = "Add an investigation note")
    @Permission(name = "Note Complaint", code = "NOTE_COMPLAINT")
    @PostMapping("/api/service-desk/complaints/{id}/notes")
    public ResponseEntity<?> note(@PathVariable UUID id, @RequestBody Note body, Authentication a) {
        return ok(service.note(id, body.note(), body.fileIds(), ctx(a)));
    }

    @Operation(summary = "Propose a resolution", description = "Sent to the customer, who accepts or escalates")
    @Permission(name = "Propose Complaint Resolution", code = "PROPOSE_COMPLAINT_RESOLUTION")
    @PostMapping("/api/service-desk/complaints/{id}/proposal")
    public ResponseEntity<?> propose(@PathVariable UUID id, @RequestBody Text body, Authentication a) {
        return ok(service.propose(id, body.text(), ctx(a)));
    }

    @Operation(summary = "Propose a refund or penalty waiver")
    @Permission(name = "Propose Complaint Remedy", code = "PROPOSE_COMPLAINT_REMEDY")
    @PostMapping("/api/service-desk/complaints/{id}/remedies")
    public ResponseEntity<?> remedy(@PathVariable UUID id, @RequestBody ServiceDesk.RemedyRequest body, Authentication a) {
        return ok(service.proposeRemedy(id, body, ctx(a)));
    }

    @Operation(summary = "Approve or reject a refund or waiver", description = "By someone other than who proposed it")
    @Permission(name = "Decide Complaint Remedy", code = "DECIDE_COMPLAINT_REMEDY")
    @PostMapping("/api/service-desk/remedies/{id}/decision")
    public ResponseEntity<?> decideRemedy(@PathVariable UUID id, @RequestBody Approve body, Authentication a) {
        return ok(service.decideRemedy(id, Boolean.TRUE.equals(body.approve()), ctx(a)));
    }

    @Operation(summary = "Close with the root cause")
    @Permission(name = "Close Complaint", code = "CLOSE_COMPLAINT")
    @PostMapping("/api/service-desk/complaints/{id}/close")
    public ResponseEntity<?> close(@PathVariable UUID id, @RequestBody Close body, Authentication a) {
        return ok(service.close(id, body.rootCause(), body.response(), ctx(a)));
    }

    @Operation(summary = "Complaint analytics", description = "Within SLA, repeat complainants, per 1,000 customers, by category and root cause, open regulator cases")
    @Permission(name = "View Complaint Analytics", code = "VIEW_COMPLAINT_ANALYTICS")
    @GetMapping("/api/service-desk/analytics")
    public ResponseEntity<?> analytics(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication a) {
        return ok(service.analytics(from, to, ctx(a)));
    }

    @Operation(summary = "Accept or escalate the resolution offered (customer)")
    @Permission(name = "Customer Complaint Answer", code = "CUSTOMER_COMPLAINT_ANSWER", exempted = true)
    @PostMapping("/api/customer/v1/me/complaints/{id}/answer")
    public ResponseEntity<?> answer(@PathVariable UUID id, @RequestBody CustomerAnswer body, Authentication a) {
        CustomerCredential c = customerAuth.credentialOf(ctx(a).userId());
        return ok(service.respond(c.getTenantId(), c.getCustomerId(), id, Boolean.TRUE.equals(body.accept()), body.reason()));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Help articles", description = "The questions and answers the customer help assistant uses, with how often each was shown and found helpful")
    @Permission(name = "View Help Articles", code = "VIEW_HELP_ARTICLES")
    @GetMapping("/api/service-desk/faq")
    public ResponseEntity<?> faq(Authentication a) {
        return ok(faqAssistant.all(ctx(a)));
    }

    @Operation(summary = "Add a help article")
    @Permission(name = "Manage Help Articles", code = "MANAGE_HELP_ARTICLES")
    @PostMapping("/api/service-desk/faq")
    public ResponseEntity<?> addFaq(@RequestBody tz.com.microfinace.support.services.FaqAssistant.ArticleRequest body, Authentication a) {
        return ok(faqAssistant.save(null, body, ctx(a)));
    }

    @Operation(summary = "Change a help article")
    @Permission(name = "Edit Help Article", code = "EDIT_HELP_ARTICLE")
    @PutMapping("/api/service-desk/faq/{id}")
    public ResponseEntity<?> editFaq(@PathVariable UUID id, @RequestBody tz.com.microfinace.support.services.FaqAssistant.ArticleRequest body, Authentication a) {
        return ok(faqAssistant.save(id, body, ctx(a)));
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
