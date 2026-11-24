package tz.com.microfinace.migration.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.migration.dto.CreateMigrationRequest;
import tz.com.microfinace.migration.dto.MigrationCommentRequest;
import tz.com.microfinace.migration.entities.MigrationKind;
import tz.com.microfinace.migration.entities.RowStatus;
import tz.com.microfinace.migration.services.MigrationService;
import tz.com.microfinace.migration.services.MigrationTemplates;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

/** Data migration toolkit (E-19, FR-TEN-14): templates, upload, trial load and reconciliation, sign-off, cut-over. */
@Tag(name = "Migration Controller", description = "Move an institution's legacy customers, savings, loans and trial balance onto the platform")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/migrations")
public class MigrationController {
    private final MigrationService migrationService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Template", description = "CSV header and an example line: customers, savings-accounts, loans, loan-schedules, gl-balances")
    @Permission(name = "Download Migration Template", code = "DOWNLOAD_MIGRATION_TEMPLATE")
    @GetMapping(value = "/templates/{kind}", produces = "text/csv")
    public ResponseEntity<String> template(@PathVariable String kind) {
        MigrationKind k = kind(kind);
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + kind + "-template.csv\"")
                .contentType(new MediaType("text", "csv")).body(MigrationTemplates.csv(k));
    }

    @Operation(summary = "Template columns", description = "Columns of a template with whether they are required and what they hold")
    @Permission(name = "View Migration Template Columns", code = "VIEW_MIGRATION_TEMPLATE_COLUMNS")
    @GetMapping("/templates/{kind}/columns")
    public ResponseEntity<?> columns(@PathVariable String kind) {
        return apiResponseUtil.getResponse(MigrationTemplates.columns(kind(kind)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Start a migration", description = "One open migration per institution; the cut-over date is the as-of date of the legacy balances")
    @Permission(name = "Create Migration", code = "CREATE_MIGRATION")
    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody CreateMigrationRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(migrationService.create(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Migrations")
    @Permission(name = "View Migrations", code = "VIEW_MIGRATIONS")
    @GetMapping
    public ResponseEntity<?> list(Authentication authentication) {
        return apiResponseUtil.getResponse(migrationService.list(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Migration", description = "Status, file counts and the last reconciliation")
    @Permission(name = "View Migration", code = "VIEW_MIGRATION")
    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(migrationService.get(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Upload a file", description = "Replaces this kind's file (CSV, UTF-8), or with append=true adds another part of a file split at the line limit; a checked or signed-off migration goes back to draft")
    @Permission(name = "Upload Migration File", code = "UPLOAD_MIGRATION_FILE")
    @PostMapping(value = "/{id}/files/{kind}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(@PathVariable UUID id, @PathVariable String kind, @RequestParam("file") MultipartFile file,
                                    @RequestParam(defaultValue = "false") boolean append, Authentication authentication) throws IOException {
        if (file.isEmpty()) throw new AfriException("The file is empty", ResponseEnum.VALIDATION_ERROR);
        String csv = new String(file.getBytes(), StandardCharsets.UTF_8);
        return apiResponseUtil.getResponse(migrationService.upload(id, kind(kind), csv, append, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Rows", description = "Uploaded lines with their outcome; status=INVALID lists what to fix")
    @Permission(name = "View Migration Rows", code = "VIEW_MIGRATION_ROWS")
    @GetMapping("/{id}/rows")
    public ResponseEntity<?> rows(@PathVariable UUID id, @RequestParam(required = false) String kind, @RequestParam(required = false) RowStatus status,
                                  @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "100") int size, Authentication authentication) {
        return apiResponseUtil.getResponse(migrationService.rows(id, kind == null ? null : kind(kind), status, PageRequest.of(page, Math.min(size, 500)),
                ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Trial load", description = "Loads everything and rolls it back: row errors and the balance reconciliation")
    @Permission(name = "Check Migration", code = "CHECK_MIGRATION")
    @PostMapping("/{id}/check")
    public ResponseEntity<?> check(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(migrationService.check(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Sign off", description = "Business sign-off of a clean reconciliation, by someone other than whoever ran the check")
    @Permission(name = "Approve Migration", code = "APPROVE_MIGRATION")
    @PostMapping("/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, @Valid @RequestBody(required = false) MigrationCommentRequest request,
                                     Authentication authentication) {
        return apiResponseUtil.getResponse(migrationService.approve(id, request == null ? null : request.comment(), ctx(authentication)),
                ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Cut over", description = "Loads the signed-off migration for real and posts the opening journal; all or nothing")
    @Permission(name = "Cut Over Migration", code = "CUT_OVER_MIGRATION")
    @PostMapping("/{id}/cut-over")
    public ResponseEntity<?> cutOver(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(migrationService.cutOver(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Cancel")
    @Permission(name = "Cancel Migration", code = "CANCEL_MIGRATION")
    @PostMapping("/{id}/cancel")
    public ResponseEntity<?> cancel(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(migrationService.cancel(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Mapping export", description = "Legacy reference → new customer, account and loan numbers (CSV)")
    @Permission(name = "Export Migration Mapping", code = "EXPORT_MIGRATION_MAPPING")
    @GetMapping(value = "/{id}/mapping/export", produces = "text/csv")
    public ResponseEntity<String> mapping(@PathVariable UUID id, Authentication authentication) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"migration-mapping.csv\"")
                .contentType(new MediaType("text", "csv")).body(migrationService.mappingCsv(id, ctx(authentication)));
    }

    /** customers | savings-accounts | loans | loan-schedules | gl-balances, or the enum name. */
    static MigrationKind kind(String value) {
        String v = value.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        return switch (v) {
            case "CUSTOMERS" -> MigrationKind.CUSTOMER;
            case "SAVINGS_ACCOUNTS" -> MigrationKind.SAVINGS_ACCOUNT;
            case "LOANS" -> MigrationKind.LOAN;
            case "LOAN_SCHEDULES" -> MigrationKind.LOAN_SCHEDULE;
            case "GL_BALANCES" -> MigrationKind.GL_BALANCE;
            default -> {
                try {
                    yield MigrationKind.valueOf(v);
                } catch (IllegalArgumentException e) {
                    throw new AfriException("Unknown file " + value + "; use customers, savings-accounts, loans, loan-schedules or gl-balances",
                            ResponseEnum.NOT_FOUND);
                }
            }
        };
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
