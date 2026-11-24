package tz.com.microfinace.valueChain.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.valueChain.services.ValueChain;

import java.util.Map;
import java.util.UUID;

/** Agricultural value-chain finance (BP-70): agreements, deliveries, supplier payments, offtaker and insurance remittances. */
@Tag(name = "Value Chain Controller", description = "Tripartite agreements, input deliveries, supplier payments, offtaker deductions and insurance payouts")
@RestController
@RequestMapping("/api/value-chain")
@RequiredArgsConstructor
public class ValueChainController {
    private final ValueChain service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Agreements")
    @Permission(name = "View Value-chain Agreements", code = "VIEW_VC_AGREEMENTS")
    @GetMapping("/agreements")
    public ResponseEntity<?> agreements(Authentication a) {
        return ok(service.agreements(ctx(a)));
    }

    @Operation(summary = "Draft a tripartite agreement", description = "Group, supplier, offtaker, crop calendar, loan product, input package, insurance policy, signed documents")
    @Permission(name = "Create Value-chain Agreement", code = "CREATE_VC_AGREEMENT")
    @PostMapping("/agreements")
    public ResponseEntity<?> create(@RequestBody ValueChain.AgreementRequest body, Authentication a) {
        return ok(service.create(body, ctx(a)));
    }

    @Operation(summary = "An agreement", description = "Deliveries, supplier payments, remittances and the position")
    @Permission(name = "View Value-chain Agreement", code = "VIEW_VC_AGREEMENT")
    @GetMapping("/agreements/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Approve or reject an agreement", description = "By someone other than who drafted it")
    @Permission(name = "Approve Value-chain Agreement", code = "APPROVE_VC_AGREEMENT")
    @PostMapping("/agreements/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody Map<String, Boolean> body, Authentication a) {
        return ok(service.decide(id, Boolean.TRUE.equals(body.get("approve")), ctx(a)));
    }

    @Operation(summary = "Record a delivery to a farmer", description = "Against a delivery note, for the farmer's loan application")
    @Permission(name = "Record Input Delivery", code = "RECORD_INPUT_DELIVERY")
    @PostMapping("/agreements/{id}/deliveries")
    public ResponseEntity<?> deliver(@PathVariable UUID id, @RequestBody ValueChain.DeliveryRequest body, Authentication a) {
        return ok(service.recordDelivery(id, body, ctx(a)));
    }

    @Operation(summary = "Confirm a delivery", description = "By someone other than who recorded it; the signed note attached")
    @Permission(name = "Confirm Input Delivery", code = "CONFIRM_INPUT_DELIVERY")
    @PostMapping("/deliveries/{id}/confirm")
    public ResponseEntity<?> confirm(@PathVariable UUID id, Authentication a) {
        return ok(service.confirmDelivery(id, ctx(a)));
    }

    @Operation(summary = "Prepare the supplier's payment", description = "For the confirmed deliveries whose loans are paid out")
    @Permission(name = "Prepare Supplier Payment", code = "PREPARE_SUPPLIER_PAYMENT")
    @PostMapping("/agreements/{id}/supplier-payments")
    public ResponseEntity<?> prepare(@PathVariable UUID id, Authentication a) {
        return ok(service.prepareSupplierPayment(id, ctx(a)));
    }

    @Operation(summary = "Approve and record the supplier's payment", description = "With the bank transfer reference; not by the preparer")
    @Permission(name = "Pay Supplier", code = "PAY_SUPPLIER")
    @PostMapping("/supplier-payments/{id}/pay")
    public ResponseEntity<?> pay(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.paySupplier(id, body == null ? null : body.get("bankReference"), ctx(a)));
    }

    @Operation(summary = "Import a remittance file", description = "OFFTAKER deductions or INSURANCE payouts: the amount received and a row per farmer")
    @Permission(name = "Import Value-chain Remittance", code = "IMPORT_VC_REMITTANCE")
    @PostMapping("/agreements/{id}/remittances")
    public ResponseEntity<?> importRemittance(@PathVariable UUID id, @RequestBody ValueChain.RemittanceRequest body, Authentication a) {
        return ok(service.importRemittance(id, body, ctx(a)));
    }

    @Operation(summary = "A remittance", description = "Its rows: matched, applied, shortfall, overpaid, unmatched")
    @Permission(name = "View Value-chain Remittance", code = "VIEW_VC_REMITTANCE")
    @GetMapping("/remittances/{id}")
    public ResponseEntity<?> remittance(@PathVariable UUID id, Authentication a) {
        return ok(service.remittance(id, ctx(a)));
    }

    @Operation(summary = "Apply a reconciled remittance", description = "To each farmer's loan; excess and unmatched to suspense; not by the importer")
    @Permission(name = "Apply Value-chain Remittance", code = "APPLY_VC_REMITTANCE")
    @PostMapping("/remittances/{id}/apply")
    public ResponseEntity<?> apply(@PathVariable UUID id, Authentication a) {
        return ok(service.applyRemittance(id, ctx(a)));
    }

    @Operation(summary = "Farmers still owing", description = "For the group guarantee and collections")
    @Permission(name = "View Value-chain Shortfalls", code = "VIEW_VC_SHORTFALLS")
    @GetMapping("/agreements/{id}/shortfalls")
    public ResponseEntity<?> shortfalls(@PathVariable UUID id, Authentication a) {
        return ok(service.shortfalls(id, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
