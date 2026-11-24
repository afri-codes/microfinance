package tz.com.microfinace.localisation.controllers;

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
import tz.com.microfinace.localisation.services.Localisation;

import java.time.LocalDate;
import java.util.UUID;

/** Country packs, holidays, translations, accessibility needs and rollout readiness (BP-79). */
@Tag(name = "Localisation Controller", description = "Country packs, business calendar, UI translations and coverage, customer accessibility, go-live readiness")
@RestController
@RequiredArgsConstructor
public class LocalisationController {
    private final Localisation service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "UI strings in a language", description = "Built-in, then the institution's wording; English for anything missing; direction ltr or rtl")
    @GetMapping("/api/public/i18n/{locale}")
    public ResponseEntity<?> bundle(@PathVariable String locale, @RequestParam(required = false) String institution) {
        return ok(service.bundle(locale, institution));
    }

    @Operation(summary = "Country packs")
    @Permission(name = "View Country Packs", code = "VIEW_COUNTRY_PACKS")
    @GetMapping("/api/localisation/country-packs")
    public ResponseEntity<?> packs(Authentication a) {
        return ok(service.packs());
    }

    @Operation(summary = "Holidays of a year")
    @Permission(name = "View Holidays", code = "VIEW_HOLIDAYS")
    @GetMapping("/api/localisation/holidays")
    public ResponseEntity<?> holidays(@RequestParam(required = false) Integer year, Authentication a) {
        return ok(service.holidays(year == null ? LocalDate.now().getYear() : year, ctx(a)));
    }

    @Operation(summary = "Put the country pack's holidays of a year on the calendar", description = "Fixed dates and Easter; moveable feasts are added by hand")
    @Permission(name = "Apply Pack Holidays", code = "APPLY_PACK_HOLIDAYS")
    @PostMapping("/api/localisation/holidays/apply")
    public ResponseEntity<?> apply(@RequestParam(required = false) Integer year, Authentication a) {
        return ok(service.applyHolidays(year == null ? LocalDate.now().getYear() : year, ctx(a)));
    }

    @Operation(summary = "Add a holiday", description = "E.g. Eid al-Fitr once announced")
    @Permission(name = "Add Holiday", code = "ADD_HOLIDAY")
    @PostMapping("/api/localisation/holidays")
    public ResponseEntity<?> addHoliday(@RequestBody Localisation.HolidayRequest body, Authentication a) {
        return ok(service.addHoliday(body, ctx(a)));
    }

    @Operation(summary = "Remove a future holiday")
    @Permission(name = "Remove Holiday", code = "REMOVE_HOLIDAY")
    @DeleteMapping("/api/localisation/holidays/{id}")
    public ResponseEntity<?> removeHoliday(@PathVariable UUID id, Authentication a) {
        service.removeHoliday(id, ctx(a));
        return ok(null);
    }

    @Operation(summary = "The institution's wording of a UI string", description = "Placeholders such as {days} are kept")
    @Permission(name = "Translate UI String", code = "TRANSLATE_UI_STRING")
    @PutMapping("/api/localisation/translations")
    public ResponseEntity<?> translate(@RequestBody Localisation.TranslationRequest body, Authentication a) {
        return ok(service.translate(body, ctx(a)));
    }

    @Operation(summary = "Translation coverage", description = "For each language served: UI strings and SMS wordings missing")
    @Permission(name = "View Translation Coverage", code = "VIEW_TRANSLATION_COVERAGE")
    @GetMapping("/api/localisation/coverage")
    public ResponseEntity<?> coverage(Authentication a) {
        return ok(service.coverage(ctx(a)));
    }

    @Operation(summary = "A customer's accessibility needs")
    @Permission(name = "View Customer Accessibility", code = "VIEW_CUSTOMER_ACCESSIBILITY")
    @GetMapping("/api/localisation/customers/{id}/accessibility")
    public ResponseEntity<?> accessibility(@PathVariable UUID id, Authentication a) {
        return ok(service.accessibility(id, ctx(a)).orElse(null));
    }

    @Operation(summary = "Record a customer's accessibility needs", description = "With their agreement; they decide how key facts are delivered")
    @Permission(name = "Record Customer Accessibility", code = "RECORD_CUSTOMER_ACCESSIBILITY")
    @PutMapping("/api/localisation/customers/{id}/accessibility")
    public ResponseEntity<?> setAccessibility(@PathVariable UUID id, @RequestBody Localisation.AccessibilityRequest body, Authentication a) {
        return ok(service.setAccessibility(id, body, ctx(a)));
    }

    @Operation(summary = "Go-live readiness (BP-79)", description = "Legal, country pack, payments, identity and bureau, language and accessibility, infrastructure, pilot")
    @Permission(name = "View Rollout Readiness", code = "VIEW_ROLLOUT_READINESS")
    @GetMapping("/api/localisation/readiness")
    public ResponseEntity<?> readiness(Authentication a) {
        return ok(service.readiness(ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
