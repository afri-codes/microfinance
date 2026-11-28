package tz.com.microfinace.selfService.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;

import java.time.LocalDate;
import java.util.UUID;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.privacy.entities.DsrType;
import tz.com.microfinace.selfService.services.MeService;

/**
 * The customer app and portal (BP-42, API spec section 3). Customer accounts only (UserTypeAccessConfig); every
 * call is limited to the signed-in customer's own records, so no staff permission applies.
 */
@Tag(name = "Customer Self-service Controller", description = "Own accounts, statements, payments, loan requests and signing, guarantees, documents, complaints, privacy, consents")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/customer/v1/me")
public class MeController {
    private final MeService meService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record PreferencesRequest(String language, Boolean reminders) {
    }

    public record CodeRequest(String code) {
    }

    public record PinRequest(String pin) {
    }

    public record DocumentRequest(DocumentType type, String base64File, String documentNumber) {
    }

    public record PrivacyRequest(DsrType type, String details) {
    }

    @Operation(summary = "Profile", description = "Name, masked phone, language, reminders")
    @Permission(name = "Customer Profile", code = "CUSTOMER_ME", exempted = true)
    @GetMapping
    public ResponseEntity<?> me(Authentication a) {
        return ok(meService.me(ctx(a)));
    }

    @Operation(summary = "Language and notification preferences")
    @Permission(name = "Customer Preferences", code = "CUSTOMER_PREFERENCES", exempted = true)
    @PutMapping("/preferences")
    public ResponseEntity<?> preferences(@RequestBody PreferencesRequest r, Authentication a) {
        return ok(meService.preferences(r.language(), r.reminders(), ctx(a)));
    }

    @Operation(summary = "Accounts", description = "Loans and savings summary (FR-CHN-01)")
    @Permission(name = "Customer Accounts", code = "CUSTOMER_ACCOUNTS", exempted = true)
    @GetMapping("/accounts")
    public ResponseEntity<?> accounts(Authentication a) {
        return ok(meService.accounts(ctx(a)));
    }

    @Operation(summary = "A loan with its schedule and transactions")
    @Permission(name = "Customer Loan", code = "CUSTOMER_LOAN", exempted = true)
    @GetMapping("/loans/{id}")
    public ResponseEntity<?> loan(@PathVariable UUID id, Authentication a) {
        return ok(meService.loan(id, ctx(a)));
    }

    @Operation(summary = "Cooling-off quote of a loan")
    @Permission(name = "Customer Cooling Off", code = "CUSTOMER_COOLING_OFF", exempted = true)
    @GetMapping("/loans/{id}/cooling-off")
    public ResponseEntity<?> coolingOff(@PathVariable UUID id, Authentication a) {
        return ok(meService.coolingOff(id, ctx(a)));
    }

    @Operation(summary = "Savings transactions", description = "Up to a year; default the last month")
    @Permission(name = "Customer Savings Transactions", code = "CUSTOMER_SAVINGS_TRANSACTIONS", exempted = true)
    @GetMapping("/savings/{id}/transactions")
    public ResponseEntity<?> transactions(@PathVariable UUID id, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication a) {
        return ok(meService.statement(id, from, to, ctx(a)));
    }

    @Operation(summary = "Statement PDF")
    @Permission(name = "Customer Statement", code = "CUSTOMER_STATEMENT", exempted = true)
    @GetMapping(value = "/statements", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> statement(@RequestParam UUID accountId, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication a) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"statement.pdf\"").contentType(MediaType.APPLICATION_PDF)
                .body(meService.statementPdf(accountId, from, to, ctx(a)));
    }

    @Operation(summary = "Pay by mobile money", description = "An STK push to your phone for a loan or savings account; send an Idempotency-Key (FR-CHN-02)")
    @Permission(name = "Customer Payment", code = "CUSTOMER_PAYMENT", exempted = true)
    @PostMapping("/payments")
    public ResponseEntity<?> pay(@RequestBody MeService.PayRequest r, @RequestHeader(value = "Idempotency-Key", required = false) String key, Authentication a) {
        return ok(meService.pay(r, key, "APP", ctx(a)));
    }

    @Operation(summary = "Payment status")
    @Permission(name = "Customer Payment Status", code = "CUSTOMER_PAYMENT_STATUS", exempted = true)
    @GetMapping("/payments/{id}")
    public ResponseEntity<?> payment(@PathVariable UUID id, Authentication a) {
        return ok(meService.payment(id, ctx(a)));
    }

    @Operation(summary = "Pre-approved offers")
    @Permission(name = "Customer Offers", code = "CUSTOMER_OFFERS", exempted = true)
    @GetMapping("/offers")
    public ResponseEntity<?> offers(Authentication a) {
        return ok(meService.offers(ctx(a)));
    }

    @Operation(summary = "Apply or top up", description = "Submitted at once; scoring decides, others go to your officer (FR-CHN-03)")
    @Permission(name = "Customer Loan Request", code = "CUSTOMER_LOAN_REQUEST", exempted = true)
    @PostMapping("/loan-requests")
    public ResponseEntity<?> request(@RequestBody MeService.LoanRequest r, Authentication a) {
        return ok(meService.requestLoan(r, "SELF_SERVICE", ctx(a)));
    }

    @Operation(summary = "Your loan requests")
    @Permission(name = "Customer Loan Requests", code = "CUSTOMER_LOAN_REQUESTS", exempted = true)
    @GetMapping("/loan-requests")
    public ResponseEntity<?> requests(Authentication a) {
        return ok(meService.loanRequests(ctx(a)));
    }

    @Operation(summary = "Key facts of an approved request", description = "Read in the app before signing")
    @Permission(name = "Customer Key Facts", code = "CUSTOMER_KEY_FACTS", exempted = true)
    @GetMapping("/loan-requests/{id}/key-facts")
    public ResponseEntity<?> keyFacts(@PathVariable UUID id, Authentication a) {
        return ok(meService.keyFacts(id, ctx(a)));
    }

    @Operation(summary = "The offer PDF")
    @Permission(name = "Customer Offer Document", code = "CUSTOMER_OFFER_DOCUMENT", exempted = true)
    @GetMapping(value = "/loan-requests/{id}/offer", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> offerPdf(@PathVariable UUID id, Authentication a) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).body(meService.offerPdf(id, ctx(a)));
    }

    @Operation(summary = "Send the signing code")
    @Permission(name = "Customer Signing Code", code = "CUSTOMER_SIGNING_CODE", exempted = true)
    @PostMapping("/loan-requests/{id}/code")
    public ResponseEntity<?> code(@PathVariable UUID id, Authentication a) {
        return ok(meService.sendSigningCode(id, ctx(a)));
    }

    @Operation(summary = "Accept and sign with the code")
    @Permission(name = "Customer Accept Loan", code = "CUSTOMER_ACCEPT_LOAN", exempted = true)
    @PostMapping("/loan-requests/{id}/accept")
    public ResponseEntity<?> accept(@PathVariable UUID id, @RequestBody CodeRequest r, HttpServletRequest http, Authentication a) {
        return ok(meService.accept(id, r.code(), http.getRemoteAddr(), ctx(a)));
    }

    @Operation(summary = "Guarantee requests", description = "With what you already guarantee and your limit (FR-CHN-04)")
    @Permission(name = "Customer Guarantee Requests", code = "CUSTOMER_GUARANTEE_REQUESTS", exempted = true)
    @GetMapping("/guarantee-requests")
    public ResponseEntity<?> guarantees(Authentication a) {
        return ok(meService.guarantees(ctx(a)));
    }

    @Operation(summary = "Accept a guarantee", description = "With your PIN; within your exposure limit")
    @Permission(name = "Customer Accept Guarantee", code = "CUSTOMER_ACCEPT_GUARANTEE", exempted = true)
    @PostMapping("/guarantee-requests/{applicationId}/accept")
    public ResponseEntity<?> acceptGuarantee(@PathVariable UUID applicationId, @RequestBody PinRequest r, Authentication a) {
        return ok(meService.decideGuarantee(applicationId, true, r.pin(), ctx(a)));
    }

    @Operation(summary = "Decline a guarantee", description = "With your PIN")
    @Permission(name = "Customer Decline Guarantee", code = "CUSTOMER_DECLINE_GUARANTEE", exempted = true)
    @PostMapping("/guarantee-requests/{applicationId}/decline")
    public ResponseEntity<?> declineGuarantee(@PathVariable UUID applicationId, @RequestBody PinRequest r, Authentication a) {
        return ok(meService.decideGuarantee(applicationId, false, r.pin(), ctx(a)));
    }

    @Operation(summary = "Upload a KYC document", description = "Base64; checked by type and size; goes to the KYC queue")
    @Permission(name = "Customer Upload Document", code = "CUSTOMER_UPLOAD_DOCUMENT", exempted = true)
    @PostMapping("/documents")
    public ResponseEntity<?> document(@RequestBody DocumentRequest r, Authentication a) {
        return ok(meService.uploadDocument(r.type(), r.base64File(), r.documentNumber(), ctx(a)));
    }

    @Operation(summary = "Log a complaint or service request")
    @Permission(name = "Customer Complaint", code = "CUSTOMER_COMPLAINT", exempted = true)
    @PostMapping("/complaints")
    public ResponseEntity<?> complain(@RequestBody MeService.ComplaintRequest r, Authentication a) {
        return ok(meService.complain(r, "APP", ctx(a)));
    }

    @Operation(summary = "Your complaints")
    @Permission(name = "Customer Complaints", code = "CUSTOMER_COMPLAINTS", exempted = true)
    @GetMapping("/complaints")
    public ResponseEntity<?> complaints(Authentication a) {
        return ok(meService.complaints(ctx(a)));
    }

    @Operation(summary = "Privacy request", description = "Access, portability, correction, erasure, objection or human review")
    @Permission(name = "Customer Privacy Request", code = "CUSTOMER_PRIVACY_REQUEST", exempted = true)
    @PostMapping("/privacy-requests")
    public ResponseEntity<?> privacy(@RequestBody PrivacyRequest r, Authentication a) {
        return ok(meService.privacyRequest(r.type(), r.details(), ctx(a)));
    }

    @Operation(summary = "Consent dashboard", description = "What you agreed to (FR-CHN-05)")
    @Permission(name = "Customer Consents", code = "CUSTOMER_CONSENTS", exempted = true)
    @GetMapping("/consents")
    public ResponseEntity<?> consents(Authentication a) {
        return ok(meService.consents(ctx(a)));
    }

    @Operation(summary = "Withdraw a consent")
    @Permission(name = "Customer Withdraw Consent", code = "CUSTOMER_WITHDRAW_CONSENT", exempted = true)
    @DeleteMapping("/consents/{purpose}")
    public ResponseEntity<?> withdraw(@PathVariable String purpose, Authentication a) {
        return ok(meService.withdrawConsent(purpose, ctx(a)));
    }

    @Operation(summary = "Register this phone for notifications", description = "pushToken from the app's messaging SDK; refreshed on each start")
    @Permission(name = "Customer Register Device", code = "CUSTOMER_REGISTER_DEVICE", exempted = true)
    @PostMapping("/devices")
    public ResponseEntity<?> registerDevice(@RequestBody MeService.DeviceRequest body, Authentication a) {
        return ok(meService.registerDevice(body, ctx(a)));
    }

    @Operation(summary = "My devices")
    @Permission(name = "Customer Devices", code = "CUSTOMER_DEVICES", exempted = true)
    @GetMapping("/devices")
    public ResponseEntity<?> devices(Authentication a) {
        return ok(meService.devices(ctx(a)));
    }

    @Operation(summary = "Remove a device", description = "It stops receiving notifications")
    @Permission(name = "Customer Remove Device", code = "CUSTOMER_REMOVE_DEVICE", exempted = true)
    @DeleteMapping("/devices/{id}")
    public ResponseEntity<?> removeDevice(@PathVariable UUID id, Authentication a) {
        return ok(meService.removeDevice(id, ctx(a)));
    }

    @Operation(summary = "Ask a question", description = "Answers from the institution's help articles in the customer's language; offerPerson when none fits")
    @Permission(name = "Customer Help Ask", code = "CUSTOMER_HELP_ASK", exempted = true)
    @PostMapping("/help/ask")
    public ResponseEntity<?> ask(@RequestBody java.util.Map<String, String> body, Authentication a) {
        return ok(meService.ask(body.get("question"), ctx(a)));
    }

    @Operation(summary = "That answer helped")
    @Permission(name = "Customer Help Helpful", code = "CUSTOMER_HELP_HELPFUL", exempted = true)
    @PostMapping("/help/articles/{id}/helpful")
    public ResponseEntity<?> helpful(@PathVariable UUID id, Authentication a) {
        meService.helpful(id, ctx(a));
        return ok(java.util.Map.of("thanks", true));
    }

    @Operation(summary = "Talk to a person", description = "Opens a service request with the question")
    @Permission(name = "Customer Help Person", code = "CUSTOMER_HELP_PERSON", exempted = true)
    @PostMapping("/help/person")
    public ResponseEntity<?> askPerson(@RequestBody java.util.Map<String, String> body, @RequestHeader(value = "X-Channel", required = false) String channel,
                                       Authentication a) {
        return ok(meService.askPerson(body.get("question"), channel == null ? "APP" : channel, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
