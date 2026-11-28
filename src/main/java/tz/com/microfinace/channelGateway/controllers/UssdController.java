package tz.com.microfinace.channelGateway.controllers;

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
import tz.com.microfinace.channelGateway.services.UssdService;

/** USSD aggregator callback (BP-72, API spec section 5) and the short-code mapping (platform staff). */
@Tag(name = "USSD Controller", description = "Aggregator sessions answered with CON or END screens; short codes per institution")
@RestController
@RequiredArgsConstructor
public class UssdController {
    private final UssdService ussdService;
    private final tz.com.microfinace.channelGateway.services.IvrService ivrService;
    private final ApiResponseUtil apiResponseUtil;

    public record MappingRequest(String serviceCode, String institution, String aggregatorKey) {
    }

    @Operation(summary = "A USSD step", description = "Form or query fields sessionId, msisdn (or phoneNumber), serviceCode, text; header X-Ussd-Key")
    @Permission(name = "USSD Session", code = "USSD_SESSION", exempted = true)
    @PostMapping(value = "/api/public/ussd/v1/session", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> session(@RequestParam String sessionId, @RequestParam(required = false) String msisdn,
                                          @RequestParam(required = false) String phoneNumber, @RequestParam String serviceCode,
                                          @RequestParam(required = false, defaultValue = "") String text, @RequestHeader(value = "X-Ussd-Key", required = false) String key) {
        try {
            return ResponseEntity.ok(ussdService.handle(new UssdService.Request(sessionId, msisdn != null ? msisdn : phoneNumber, serviceCode, text), key));
        } catch (afriUtils.responses.AfriException e) {
            return ResponseEntity.status(401).body("END Service unavailable.");
        }
    }

    @Operation(summary = "An IVR step (voice gateway callback)", description = "Form fields sessionId, callerNumber, destinationNumber (the IVR number, mapped like a "
            + "short code), dtmfDigits; header X-Ussd-Key. Answers gateway XML: GetDigits with a prompt, or Say and end")
    @Permission(name = "IVR Call", code = "IVR_CALL", exempted = true)
    @PostMapping(value = "/api/public/ivr/v1/call", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> ivr(@RequestParam String sessionId, @RequestParam String callerNumber, @RequestParam String destinationNumber,
                                      @RequestParam(required = false) String dtmfDigits, @RequestHeader(value = "X-Ussd-Key", required = false) String key) {
        return ResponseEntity.ok(ivrService.handle(new tz.com.microfinace.channelGateway.services.IvrService.Request(sessionId, callerNumber, destinationNumber, dtmfDigits), key));
    }

    @Operation(summary = "Map a USSD short code to an institution", description = "With the aggregator's key (stored as a hash)")
    @Permission(name = "Map USSD Code", code = "MAP_USSD_CODE")
    @PutMapping("/api/platform/ussd-codes")
    public ResponseEntity<?> map(@RequestBody MappingRequest r) {
        var c = ussdService.map(r.serviceCode(), r.institution(), r.aggregatorKey());
        return apiResponseUtil.getResponse(java.util.Map.of("serviceCode", c.getServiceCode(), "tenantId", c.getTenantId(), "active", c.isActive()), ResponseEnum.SUCCESS);
    }
}
