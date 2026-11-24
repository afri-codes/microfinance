package tz.com.microfinace.documentGeneration.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.documentGeneration.dto.DeclineOfferRequest;
import tz.com.microfinace.documentGeneration.dto.IssueOfferRequest;
import tz.com.microfinace.documentGeneration.dto.SignOfferRequest;
import tz.com.microfinace.documentGeneration.dto.WetSignatureRequest;
import tz.com.microfinace.documentGeneration.services.LoanOfferService;

import java.util.UUID;

/** Loan offer letters, key facts statements and e-signature by OTP (FR-LON-11, BP-21, BP-64). */
@Tag(name = "Loan Offer Controller", description = "Issue the offer and key facts, send the signing code, sign, decline, download, verify")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/loan-offers")
public class LoanOfferController {
    private final LoanOfferService offerService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Issue an offer", description = "For an approved application: key facts in English or Swahili, PDF in the vault, SMS to the customer")
    @Permission(name = "Issue Loan Offer", code = "ISSUE_LOAN_OFFER")
    @PostMapping
    public ResponseEntity<?> issue(@Valid @RequestBody IssueOfferRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(offerService.issue(request.applicationId(), request.language(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Offers of an application", description = "Newest first")
    @Permission(name = "View Loan Offers", code = "VIEW_LOAN_OFFERS")
    @GetMapping
    public ResponseEntity<?> forApplication(@RequestParam UUID applicationId, Authentication authentication) {
        return apiResponseUtil.getResponse(offerService.forApplication(applicationId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Offer", description = "Status, signature details and the key facts as shown")
    @Permission(name = "View Loan Offer", code = "VIEW_LOAN_OFFER")
    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(offerService.get(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Send the signing code", description = "A one-time code to the customer's phone on file, valid 10 minutes")
    @Permission(name = "Send Offer Signing Code", code = "SEND_OFFER_SIGNING_CODE")
    @PostMapping("/{id}/code")
    public ResponseEntity<?> sendCode(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(offerService.sendCode(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Sign by OTP", description = "The customer's code and their confirmation that they understood the key facts; accepts the application")
    @Permission(name = "Sign Loan Offer", code = "SIGN_LOAN_OFFER")
    @PostMapping("/{id}/sign")
    public ResponseEntity<?> sign(@PathVariable UUID id, @Valid @RequestBody SignOfferRequest request, HttpServletRequest http,
                                  Authentication authentication) {
        return apiResponseUtil.getResponse(offerService.sign(id, request.code(), request.acknowledged(), http.getRemoteAddr(), ctx(authentication)),
                ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Record a wet signature", description = "The scanned, signed offer (uploaded as LOAN_AGREEMENT) instead of OTP")
    @Permission(name = "Record Wet Signature", code = "RECORD_WET_SIGNATURE")
    @PostMapping("/{id}/wet-signature")
    public ResponseEntity<?> wetSignature(@PathVariable UUID id, @Valid @RequestBody WetSignatureRequest request, HttpServletRequest http,
                                          Authentication authentication) {
        return apiResponseUtil.getResponse(offerService.wetSignature(id, request.fileId(), request.acknowledged(), http.getRemoteAddr(),
                ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Decline", description = "The customer does not take the offer; the application is cancelled")
    @Permission(name = "Decline Loan Offer", code = "DECLINE_LOAN_OFFER")
    @PostMapping("/{id}/decline")
    public ResponseEntity<?> decline(@PathVariable UUID id, @Valid @RequestBody DeclineOfferRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(offerService.decline(id, request.reason(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Download the PDF", description = "signed=true for the signed copy; refused if the file no longer matches its recorded hash")
    @Permission(name = "Download Loan Offer", code = "DOWNLOAD_LOAN_OFFER")
    @GetMapping(value = "/{id}/document", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> document(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean signed, Authentication authentication) {
        byte[] pdf = offerService.document(id, signed, ctx(authentication));
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"offer-" + id + (signed ? "-signed" : "") + ".pdf\"")
                .contentType(MediaType.APPLICATION_PDF).body(pdf);
    }

    @Operation(summary = "Verify", description = "Re-computes the SHA-256 of the offer and the signed copy against those recorded")
    @Permission(name = "Verify Loan Offer", code = "VERIFY_LOAN_OFFER")
    @GetMapping("/{id}/verify")
    public ResponseEntity<?> verify(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(offerService.verify(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Key facts script", description = "The key facts as spoken sentences in the offer's language, to read aloud or record (BP-64)")
    @Permission(name = "View Key Facts Script", code = "VIEW_KEY_FACTS_SCRIPT")
    @GetMapping("/{id}/key-facts/script")
    public ResponseEntity<?> script(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(offerService.script(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Record key facts delivery", description = "PRINTED, SMS (sent now), READ_ALOUD, AUDIO_RECORDING (with the file) or APP; needed before signing")
    @Permission(name = "Record Key Facts Delivery", code = "RECORD_KEY_FACTS_DELIVERY")
    @PostMapping("/{id}/deliveries")
    public ResponseEntity<?> deliver(@PathVariable UUID id, @RequestBody tz.com.microfinace.documentGeneration.dto.DeliveryRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(offerService.deliver(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Key facts deliveries")
    @Permission(name = "View Key Facts Deliveries", code = "VIEW_KEY_FACTS_DELIVERIES")
    @GetMapping("/{id}/deliveries")
    public ResponseEntity<?> deliveries(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(offerService.deliveries(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
