package tz.com.microfinace.opsGovernance.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.integration.entities.ProviderRoute;
import tz.com.microfinace.integration.services.ProviderRouter;
import tz.com.microfinace.opsGovernance.services.SupplierService;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

/** ICT third parties and provider failover (BP-75, BP-76): the platform's register and routes, and each institution's export. */
@Tag(name = "Supplier Controller", description = "Supplier register, due diligence, contracts, exit tests, provider routes and failover, regulator export")
@RestController
@RequiredArgsConstructor
public class SupplierController {
    private final SupplierService suppliers;
    private final ProviderRouter router;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Supplier register", description = "With assessments, contracts, exit tests, routes and gaps")
    @Permission(name = "View Supplier Register", code = "VIEW_SUPPLIER_REGISTER")
    @GetMapping("/api/platform/suppliers")
    public ResponseEntity<?> register(Authentication a) {
        return ok(suppliers.register(ctx(a)));
    }

    @Operation(summary = "Propose a supplier", description = "Services, data accessed and where, sub-processors, criticality, integration, institutions served, exit plan")
    @Permission(name = "Propose Supplier", code = "PROPOSE_SUPPLIER")
    @PostMapping("/api/platform/suppliers")
    public ResponseEntity<?> propose(@RequestBody SupplierService.SupplierRequest body, Authentication a) {
        return ok(suppliers.propose(body, ctx(a)));
    }

    @Operation(summary = "A supplier")
    @Permission(name = "View Supplier", code = "VIEW_SUPPLIER")
    @GetMapping("/api/platform/suppliers/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(suppliers.get(id, ctx(a)));
    }

    @Operation(summary = "Change a supplier's register entry")
    @Permission(name = "Change Supplier", code = "CHANGE_SUPPLIER")
    @PutMapping("/api/platform/suppliers/{id}")
    public ResponseEntity<?> update(@PathVariable UUID id, @RequestBody SupplierService.SupplierRequest body, Authentication a) {
        return ok(suppliers.update(id, body, ctx(a)));
    }

    @Operation(summary = "Due diligence or yearly review", description = "Certificates, pen-test summary, financial health, data location, sub-processors, exit options, outcome")
    @Permission(name = "Assess Supplier", code = "ASSESS_SUPPLIER")
    @PostMapping("/api/platform/suppliers/{id}/assessments")
    public ResponseEntity<?> assess(@PathVariable UUID id, @RequestBody SupplierService.AssessmentRequest body, Authentication a) {
        return ok(suppliers.assess(id, body, ctx(a)));
    }

    @Operation(summary = "Record the contract", description = "The mandatory clauses are checked; the supplier then goes live")
    @Permission(name = "Record Supplier Contract", code = "RECORD_SUPPLIER_CONTRACT")
    @PostMapping("/api/platform/suppliers/{id}/contracts")
    public ResponseEntity<?> contract(@PathVariable UUID id, @RequestBody SupplierService.ContractRequest body, Authentication a) {
        return ok(suppliers.contract(id, body, ctx(a)));
    }

    @Operation(summary = "Start an exit test", description = "Pins the supplier's route to the secondary provider")
    @Permission(name = "Start Supplier Exit Test", code = "START_SUPPLIER_EXIT_TEST")
    @PostMapping("/api/platform/suppliers/{id}/exit-tests")
    public ResponseEntity<?> startExit(@PathVariable UUID id, @RequestBody SupplierService.ExitTestRequest body, Authentication a) {
        return ok(suppliers.startExitTest(id, body, ctx(a)));
    }

    @Operation(summary = "Finish an exit test", description = "Lessons; the route goes back to automatic")
    @Permission(name = "Finish Supplier Exit Test", code = "FINISH_SUPPLIER_EXIT_TEST")
    @PostMapping("/api/platform/supplier-exit-tests/{id}/finish")
    public ResponseEntity<?> finishExit(@PathVariable UUID id, @RequestBody SupplierService.ExitTestRequest body, Authentication a) {
        return ok(suppliers.finishExitTest(id, body, ctx(a)));
    }

    @Operation(summary = "Terminate a supplier", description = "Only once no integration traffic goes to it")
    @Permission(name = "Terminate Supplier", code = "TERMINATE_SUPPLIER")
    @PostMapping("/api/platform/suppliers/{id}/terminate")
    public ResponseEntity<?> terminate(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(suppliers.terminate(id, body == null ? null : body.get("reason"), ctx(a)));
    }

    @Operation(summary = "What is due", description = "Overdue reviews, untested exit plans, expiring contracts and certificates")
    @Permission(name = "View Supplier Gaps", code = "VIEW_SUPPLIER_GAPS")
    @GetMapping("/api/platform/suppliers/due")
    public ResponseEntity<?> due(Authentication a) {
        return ok(suppliers.due(ctx(a)));
    }

    @Operation(summary = "Provider routes", description = "Primary and secondary per integration, state and recent events")
    @Permission(name = "View Provider Routes", code = "VIEW_PROVIDER_ROUTES")
    @GetMapping("/api/platform/provider-routes")
    public ResponseEntity<?> routes(Authentication a) {
        return ok(router.routes(ctx(a)));
    }

    @Operation(summary = "Set up a route", description = "credit-bureau, payment-rail or tax-authority; for one institution or all; the secondary endpoint and suppliers")
    @Permission(name = "Set Up Provider Route", code = "SET_UP_PROVIDER_ROUTE")
    @PutMapping("/api/platform/provider-routes")
    public ResponseEntity<?> saveRoute(@RequestBody ProviderRouter.RouteRequest body, Authentication a) {
        return ok(router.save(body, ctx(a)));
    }

    @Operation(summary = "Pin a route to one side", description = "PRIMARY or SECONDARY, with the reason; automatic failover is off until restored")
    @Permission(name = "Force Provider Route", code = "FORCE_PROVIDER_ROUTE")
    @PostMapping("/api/platform/provider-routes/{id}/force")
    public ResponseEntity<?> force(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(router.force(id, body == null || body.get("side") == null ? null : ProviderRoute.Side.valueOf(body.get("side")), body == null ? null : body.get("reason"), ctx(a)));
    }

    @Operation(summary = "Back to automatic", description = "On the primary, failing over by itself again")
    @Permission(name = "Restore Provider Route", code = "RESTORE_PROVIDER_ROUTE")
    @PostMapping("/api/platform/provider-routes/{id}/auto")
    public ResponseEntity<?> auto(@PathVariable UUID id, @RequestBody(required = false) Map<String, String> body, Authentication a) {
        return ok(router.restoreAuto(id, body == null ? null : body.get("reason"), ctx(a)));
    }

    @Operation(summary = "My institution's ICT suppliers (for the regulator)", description = "format=csv for the file")
    @Permission(name = "Export Supplier Register", code = "EXPORT_SUPPLIER_REGISTER")
    @GetMapping("/api/supplier-register")
    public ResponseEntity<?> export(@RequestParam(required = false) String format, Authentication a) {
        AuthContext ctx = ctx(a);
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        var rows = suppliers.registerFor(ctx.tenantId());
        if ("csv".equalsIgnoreCase(format)) {
            return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"ict-third-party-register.csv\"")
                    .contentType(MediaType.parseMediaType("text/csv")).body(SupplierService.csv(rows).getBytes(StandardCharsets.UTF_8));
        }
        return ok(rows);
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
