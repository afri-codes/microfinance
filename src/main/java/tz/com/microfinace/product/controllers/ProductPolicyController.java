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

/** The institution's pricing caps (regulatory limits) checked before a product goes live. */
@Tag(name = "Product Policy Controller", description = "Maximum loan rate and APR")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/product-policy")
public class ProductPolicyController {
    private final ProductService productService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Pricing caps")
    @Permission(name = "View Product Policy", code = "VIEW_PRODUCT_POLICY")
    @GetMapping
    public ResponseEntity<?> getPolicy(Authentication authentication) {
        return apiResponseUtil.getResponse(productService.getPolicy(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Set pricing caps", description = "Empty means no cap")
    @Permission(name = "Update Product Policy", code = "UPDATE_PRODUCT_POLICY")
    @PutMapping
    public ResponseEntity<?> updatePolicy(@RequestBody @Valid ProductPolicyDto request, Authentication authentication) {
        return apiResponseUtil.getResponse(productService.updatePolicy(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
