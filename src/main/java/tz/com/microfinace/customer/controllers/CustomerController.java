package tz.com.microfinace.customer.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.*;
import tz.com.microfinace.customer.entities.ChangeRequestStatus;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.services.CustomerService;

import java.util.UUID;

/** Customers of the caller's institution (BP-07, BP-11). Status changes, identity changes and merges need a second person. */
@Tag(name = "Customer Controller", description = "Onboarding, duplicate check, customer 360, lifecycle and merges")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/customers")
public class CustomerController {
    private final CustomerService customerService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Onboard a customer", description = "Individual, joint or business; starts PENDING_KYC. An ID match blocks; "
            + "a phone or email match needs duplicateJustification")
    @Permission(name = "Create Customer", code = "CREATE_CUSTOMER")
    @PostMapping
    public ResponseEntity<?> createCustomer(@RequestBody @Valid CustomerRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(customerService.createCustomer(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Check for duplicates before saving", description = "Matches on ID number (blocking), phone or email")
    @Permission(name = "Check Customer Duplicates", code = "CHECK_CUSTOMER_DUPLICATES")
    @PostMapping("/duplicate-check")
    public ResponseEntity<?> checkDuplicates(@RequestBody @Valid DuplicateCheckRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(customerService.checkDuplicates(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Search customers", description = "q = customer number, ID number, phone or part of the name")
    @Permission(name = "Search Customers", code = "SEARCH_CUSTOMERS")
    @GetMapping
    public ResponseEntity<?> searchCustomers(@RequestParam(required = false) String q,
                                             @RequestParam(required = false) CustomerStatus status,
                                             @RequestParam(required = false) UUID branchId,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size,
                                             Authentication authentication) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 200), Sort.by("createdAt").descending());
        return apiResponseUtil.getResponse(customerService.searchCustomers(q, status, branchId, pageable, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Profile completeness", description = "0 to 100 and what is missing; KYC submission needs customer.profile.min-completeness (BP-07)")
    @Permission(name = "View Customer Completeness", code = "VIEW_CUSTOMER_COMPLETENESS")
    @GetMapping("/{id}/completeness")
    public ResponseEntity<?> completeness(@PathVariable UUID id, Authentication authentication) {
        AuthContext c = ctx(authentication);
        return apiResponseUtil.getResponse(customerService.completeness(c.tenantId(), id), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Customer 360", description = "Profile, addresses, contacts, household, income, status history and pending changes; "
            + "ID number and phone are masked")
    @Permission(name = "View Customer", code = "VIEW_CUSTOMER")
    @GetMapping("/{id}")
    public ResponseEntity<?> getCustomer(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(customerService.getCustomer(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reveal personal data", description = "Unmasked ID number, phone, email and date of birth; every view is logged")
    @Permission(name = "View Customer Personal Data", code = "VIEW_CUSTOMER_PII")
    @GetMapping("/{id}/pii")
    public ResponseEntity<?> getPii(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(customerService.getPii(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update a customer", description = "Profile changes apply at once; names, date of birth, ID and phone of an active "
            + "customer wait for approval (returned as pendingChange)")
    @Permission(name = "Update Customer", code = "UPDATE_CUSTOMER")
    @PutMapping("/{id}")
    public ResponseEntity<?> updateCustomer(@PathVariable UUID id, @RequestBody @Valid CustomerRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(customerService.updateCustomer(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request a status change (maker)", description = "BLOCKED, BLACKLISTED, ACTIVE (lift), DECEASED or CLOSED; "
            + "applied when a different user approves")
    @Permission(name = "Request Customer Status Change", code = "REQUEST_CUSTOMER_STATUS_CHANGE")
    @PostMapping("/{id}/status-changes")
    public ResponseEntity<?> requestStatusChange(@PathVariable UUID id, @RequestBody @Valid StatusChangeDto request, Authentication authentication) {
        return apiResponseUtil.getResponse(customerService.requestStatusChange(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request a merge of duplicates (maker)", description = "This customer is closed into survivorId once approved")
    @Permission(name = "Request Customer Merge", code = "REQUEST_CUSTOMER_MERGE")
    @PostMapping("/{id}/merge")
    public ResponseEntity<?> requestMerge(@PathVariable UUID id, @RequestBody @Valid MergeDto request, Authentication authentication) {
        return apiResponseUtil.getResponse(customerService.requestMerge(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "List customer change requests", description = "status=PENDING_APPROVAL for the approval inbox")
    @Permission(name = "View Customer Change Requests", code = "VIEW_CUSTOMER_CHANGE_REQUESTS")
    @GetMapping("/change-requests")
    public ResponseEntity<?> getChangeRequests(@RequestParam(required = false) ChangeRequestStatus status,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size,
                                               Authentication authentication) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 200), Sort.by("createdAt").descending());
        return apiResponseUtil.getResponse(customerService.getChangeRequests(status, pageable, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve a customer change (checker)", description = "Refused if you made the request")
    @Permission(name = "Approve Customer Change", code = "APPROVE_CUSTOMER_CHANGE")
    @PostMapping("/change-requests/{requestId}/approve")
    public ResponseEntity<?> approveChange(@PathVariable UUID requestId, @RequestBody(required = false) @Valid DecisionDto decision,
                                           Authentication authentication) {
        return apiResponseUtil.getResponse(customerService.approveChange(requestId, comment(decision), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a customer change (checker)")
    @Permission(name = "Reject Customer Change", code = "REJECT_CUSTOMER_CHANGE")
    @PostMapping("/change-requests/{requestId}/reject")
    public ResponseEntity<?> rejectChange(@PathVariable UUID requestId, @RequestBody(required = false) @Valid DecisionDto decision,
                                          Authentication authentication) {
        return apiResponseUtil.getResponse(customerService.rejectChange(requestId, comment(decision), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }

    private static String comment(DecisionDto decision) {
        return decision == null ? null : decision.getComment();
    }
}
