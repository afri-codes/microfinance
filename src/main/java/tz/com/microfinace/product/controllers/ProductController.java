package tz.com.microfinace.product.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.product.dto.*;
import tz.com.microfinace.product.entities.ProductFamily;
import tz.com.microfinace.product.entities.ProductStatus;
import tz.com.microfinace.product.services.ProductService;

import java.util.UUID;

/** Product factory (BP-05, FR-PRD-01 to 07). Configuring and publishing are separate permissions. */
@Tag(name = "Product Controller", description = "Loan and savings products: drafts, simulation, approval, publishing and retirement")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/products")
public class ProductController {
    private final ProductService productService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "List products", description = "Filter by family and status")
    @Permission(name = "View Products", code = "VIEW_PRODUCTS")
    @GetMapping
    public ResponseEntity<?> getProducts(@RequestParam(required = false) ProductFamily family,
                                         @RequestParam(required = false) ProductStatus status,
                                         Authentication authentication) {
        return apiResponseUtil.getResponse(productService.getProducts(family, status, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Product with its versions")
    @Permission(name = "View Product", code = "VIEW_PRODUCT")
    @GetMapping("/{id}")
    public ResponseEntity<?> getProduct(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(productService.getProduct(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Create a product", description = "Starts version 1 as a draft")
    @Permission(name = "Create Product", code = "CREATE_PRODUCT")
    @PostMapping
    public ResponseEntity<?> createProduct(@RequestBody @Valid ProductRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(productService.createProduct(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Product history", description = "Every step with the version content before and after")
    @Permission(name = "View Product History", code = "VIEW_PRODUCT_HISTORY")
    @GetMapping("/{id}/history")
    public ResponseEntity<?> getHistory(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(productService.getHistory(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Retire a product", description = "No new sales; existing accounts continue on their version")
    @Permission(name = "Retire Product", code = "RETIRE_PRODUCT")
    @PostMapping("/{id}/retire")
    public ResponseEntity<?> retire(@PathVariable UUID id, @RequestBody @Valid CommentDto request, Authentication authentication) {
        return apiResponseUtil.getResponse(productService.retire(id, request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Create a new draft version", description = "Copied from the latest version")
    @Permission(name = "Create Product Version", code = "CREATE_PRODUCT_VERSION")
    @PostMapping("/{id}/versions")
    public ResponseEntity<?> createVersion(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(productService.createVersion(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Version details")
    @Permission(name = "View Product Version", code = "VIEW_PRODUCT_VERSION")
    @GetMapping("/{id}/versions/{v}")
    public ResponseEntity<?> getVersion(@PathVariable UUID id, @PathVariable int v, Authentication authentication) {
        return apiResponseUtil.getResponse(productService.getVersion(id, v, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Edit a draft", description = "Replaces the draft content; simulate again before submitting")
    @Permission(name = "Update Product Version", code = "UPDATE_PRODUCT_VERSION")
    @PutMapping("/{id}/versions/{v}")
    public ResponseEntity<?> updateVersion(@PathVariable UUID id, @PathVariable int v, @RequestBody @Valid VersionRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(productService.updateVersion(id, v, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Simulate", description = "Loans: schedule, APR, sample postings. Savings: projection. Inputs default to the product terms")
    @Permission(name = "Simulate Product Version", code = "SIMULATE_PRODUCT_VERSION")
    @PostMapping("/{id}/versions/{v}/simulate")
    public ResponseEntity<?> simulate(@PathVariable UUID id, @PathVariable int v, @RequestBody(required = false) @Valid SimulationRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(productService.simulate(id, v, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Submit for approval", description = "Needs a simulation of the latest changes, complete GL mapping and pricing within the caps")
    @Permission(name = "Submit Product Version", code = "SUBMIT_PRODUCT_VERSION")
    @PostMapping("/{id}/versions/{v}/submit")
    public ResponseEntity<?> submit(@PathVariable UUID id, @PathVariable int v, Authentication authentication) {
        return apiResponseUtil.getResponse(productService.submit(id, v, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Publish", description = "Checker; never the maker. The previous version stops the day before the effective date")
    @Permission(name = "Publish Product Version", code = "PUBLISH_PRODUCT_VERSION")
    @PostMapping("/{id}/versions/{v}/publish")
    public ResponseEntity<?> publish(@PathVariable UUID id, @PathVariable int v, @RequestBody(required = false) @Valid PublishRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(productService.publish(id, v, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Send back to the maker", description = "The draft returns with the reviewer's comment")
    @Permission(name = "Reject Product Version", code = "REJECT_PRODUCT_VERSION")
    @PostMapping("/{id}/versions/{v}/reject")
    public ResponseEntity<?> reject(@PathVariable UUID id, @PathVariable int v, @RequestBody @Valid CommentDto request, Authentication authentication) {
        return apiResponseUtil.getResponse(productService.reject(id, v, request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
