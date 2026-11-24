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
import tz.com.microfinace.selfService.services.CustomerAuthService;

/** Customer sign-in for the app and portal (FR-IAM-09): phone, one-time code, PIN. */
@Tag(name = "Customer Auth Controller", description = "Customer sign-in by phone, SMS code and PIN; PIN reset with the ID number")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/public/customer/v1/auth")
public class CustomerAuthController {
    private final CustomerAuthService authService;
    private final ApiResponseUtil apiResponseUtil;

    @Operation(summary = "Send a sign-in or PIN-reset code", description = "The answer is the same whether or not the number is registered")
    @Permission(name = "Customer Sign-in Code", code = "CUSTOMER_SIGN_IN_CODE", exempted = true)
    @PostMapping("/start")
    public ResponseEntity<?> start(@RequestBody CustomerAuthService.StartRequest request) {
        return apiResponseUtil.getResponse(authService.start(request), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Verify the code and the PIN", description = "Sets the PIN at the first sign-in; for a reset give the ID number and the new PIN; returns the session")
    @Permission(name = "Customer Sign-in", code = "CUSTOMER_SIGN_IN", exempted = true)
    @PostMapping("/verify")
    public ResponseEntity<?> verify(@RequestBody CustomerAuthService.VerifyRequest request) {
        return apiResponseUtil.getResponse(authService.verify(request), ResponseEnum.SUCCESS);
    }
}
