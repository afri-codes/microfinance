package tz.com.microfinace.integration.controllers;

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
import tz.com.microfinace.integration.services.ConnectionTester;

/** Integration connection tests (BP-01 step 9). */
@Tag(name = "Integration Controller", description = "Test an integration endpoint and see recent tests")
@RestController
@RequestMapping("/api/integrations/connection-tests")
@RequiredArgsConstructor
public class IntegrationController {
    private final ConnectionTester tester;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record TestRequest(String integration, String url) {
    }

    @Operation(summary = "Test a connection", description = "DNS, TLS and an HTTP answer below 500 within the timeout")
    @Permission(name = "Test Integration Connection", code = "TEST_INTEGRATION_CONNECTION")
    @PostMapping
    public ResponseEntity<?> test(@RequestBody TestRequest body, Authentication a) {
        AuthContext ctx = AuthContext.of(a, authDetailsExtractor);
        return apiResponseUtil.getResponse(tester.test(ctx.tenantId(), body.integration() == null ? "manual" : body.integration(), body.url()), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Recent connection tests")
    @Permission(name = "View Integration Connection Tests", code = "VIEW_INTEGRATION_CONNECTION_TESTS")
    @GetMapping
    public ResponseEntity<?> recent(Authentication a) {
        return apiResponseUtil.getResponse(tester.recent(AuthContext.of(a, authDetailsExtractor).tenantId()), ResponseEnum.SUCCESS);
    }
}
