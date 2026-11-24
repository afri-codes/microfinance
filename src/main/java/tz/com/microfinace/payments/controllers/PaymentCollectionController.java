package tz.com.microfinace.payments.controllers;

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
import tz.com.microfinace.payments.dto.CollectionRequest;
import tz.com.microfinace.payments.dto.ReasonRequest;
import tz.com.microfinace.payments.dto.ResolveRequest;
import tz.com.microfinace.payments.entities.CollectionStatus;
import tz.com.microfinace.payments.services.CollectionService;

import java.util.UUID;

/** Repayments and deposits collected from customers through payment-service (ClickPesa, Selcom). */
@Tag(name = "Payment Collection Controller", description = "Mobile money prompts, control numbers and checkout links through payment-service")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/payments/collections")
public class PaymentCollectionController {
    private final CollectionService collectionService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Collect a repayment or deposit", description = "Reference = loan number or savings account number. MOBILE_MONEY sends a PIN prompt; "
            + "BILLPAY returns a control number; CHECKOUT a payment link. The result is posted when payment-service reports it")
    @Permission(name = "Start Payment Collection", code = "START_PAYMENT_COLLECTION")
    @PostMapping
    public ResponseEntity<?> start(@RequestBody @Valid CollectionRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(collectionService.start(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Collections", description = "status=NEEDS_ATTENTION lists payments held in suspense")
    @Permission(name = "View Payment Collections", code = "VIEW_PAYMENT_COLLECTIONS")
    @GetMapping
    public ResponseEntity<?> search(@RequestParam(required = false) CollectionStatus status, @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size, Authentication authentication) {
        return apiResponseUtil.getResponse(collectionService.search(status, PageRequest.of(page, Math.min(size, 100)), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "A collection")
    @Permission(name = "View Payment Collection", code = "VIEW_PAYMENT_COLLECTION")
    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(collectionService.get(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Check the status now", description = "Asks payment-service and applies a final result (when the Kafka result is late)")
    @Permission(name = "Refresh Payment Collection", code = "REFRESH_PAYMENT_COLLECTION")
    @PostMapping("/{id}/refresh")
    public ResponseEntity<?> refresh(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(collectionService.refresh(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Try again", description = "After FAILED or CANCELLED: a new attempt with the same reference")
    @Permission(name = "Retry Payment Collection", code = "RETRY_PAYMENT_COLLECTION")
    @PostMapping("/{id}/retry")
    public ResponseEntity<?> retry(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(collectionService.retry(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Route a payment held in suspense", description = "To another loan or savings account")
    @Permission(name = "Resolve Payment In Suspense", code = "RESOLVE_PAYMENT_IN_SUSPENSE")
    @PostMapping("/{id}/resolve")
    public ResponseEntity<?> resolve(@PathVariable UUID id, @RequestBody @Valid ResolveRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(collectionService.resolve(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Refund a payment held in suspense", description = "Record that the money went back to the payer")
    @Permission(name = "Refund Payment In Suspense", code = "REFUND_PAYMENT_IN_SUSPENSE")
    @PostMapping("/{id}/refund")
    public ResponseEntity<?> refund(@PathVariable UUID id, @RequestBody @Valid ReasonRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(collectionService.refund(id, request.getReason(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
