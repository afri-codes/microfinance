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
import tz.com.microfinace.selfService.services.ComplaintService;

/** Staff queue of customers' complaints and service requests. */
@Tag(name = "Customer Complaint Controller", description = "Open complaints by due date; record the response")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/customer-complaints")
public class CustomerComplaintController {
    private final ComplaintService complaintService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record ResponseRequest(String response) {
    }

    @Operation(summary = "Open complaints", description = "Oldest due first")
    @Permission(name = "View Customer Complaints", code = "VIEW_CUSTOMER_COMPLAINTS")
    @GetMapping
    public ResponseEntity<?> open(Authentication a) {
        return apiResponseUtil.getResponse(complaintService.open(AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Resolve a complaint", description = "With the response given to the customer")
    @Permission(name = "Resolve Customer Complaint", code = "RESOLVE_CUSTOMER_COMPLAINT")
    @PostMapping("/{id}/resolve")
    public ResponseEntity<?> resolve(@PathVariable UUID id, @RequestBody ResponseRequest r, Authentication a) {
        return apiResponseUtil.getResponse(complaintService.resolve(id, r.response(), AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }
}
