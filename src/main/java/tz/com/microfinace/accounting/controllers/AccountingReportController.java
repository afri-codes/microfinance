package tz.com.microfinace.accounting.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.accounting.dto.*;
import tz.com.microfinace.accounting.entities.*;
import tz.com.microfinace.accounting.services.*;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.auth.services.AuthContext;

import java.time.LocalDate;
import java.util.UUID;

/** Ledger reports (BP-37 step 4, FR-FIN-07). */
@Tag(name = "Accounting Report Controller", description = "Trial balance, account statement, balance sheet and income statement; book IFRS (default), LOCAL_GAAP or REGULATORY")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/accounting-reports")
public class AccountingReportController {
    private final ReportService reportService;
    private final tz.com.microfinace.accounting.services.BookSettingsService bookSettings;
    private final ApiResponseUtil apiResponseUtil;
    private final tz.com.microfinace.accounting.services.SuspenseAgeing suspenseAgeing;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Trial balance", description = "As of a date (default today); orgUnitId for one branch")
    @Permission(name = "View Trial Balance", code = "VIEW_TRIAL_BALANCE")
    @GetMapping("/trial-balance")
    public ResponseEntity<?> trialBalance(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
                                          @RequestParam(required = false) UUID orgUnitId,
                                          @RequestParam(required = false) Book book,
                                          Authentication authentication) {
        return apiResponseUtil.getResponse(reportService.trialBalance(asOf, orgUnitId, book, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Account statement", description = "Opening balance, movements with running balance, closing balance")
    @Permission(name = "View Account Statement", code = "VIEW_ACCOUNT_STATEMENT")
    @GetMapping("/account-statement")
    public ResponseEntity<?> accountStatement(@RequestParam String accountCode,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                              @RequestParam(required = false) UUID orgUnitId,
                                              @RequestParam(required = false) Book book,
                                              Authentication authentication) {
        return apiResponseUtil.getResponse(reportService.accountStatement(accountCode, from, to, orgUnitId, book, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Balance sheet")
    @Permission(name = "View Balance Sheet", code = "VIEW_BALANCE_SHEET")
    @GetMapping("/balance-sheet")
    public ResponseEntity<?> balanceSheet(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
                                          @RequestParam(required = false) UUID orgUnitId,
                                          @RequestParam(required = false) Book book,
                                          Authentication authentication) {
        return apiResponseUtil.getResponse(reportService.balanceSheet(asOf, orgUnitId, book, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Income statement", description = "Default: from the start of the year to today")
    @Permission(name = "View Income Statement", code = "VIEW_INCOME_STATEMENT")
    @GetMapping("/income-statement")
    public ResponseEntity<?> incomeStatement(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                             @RequestParam(required = false) UUID orgUnitId,
                                             @RequestParam(required = false) Book book,
                                             Authentication authentication) {
        return apiResponseUtil.getResponse(reportService.incomeStatement(from, to, orgUnitId, book, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Suspense ageing", description = "Each suspense account per branch and currency: open items by age, oldest first; past the policy age is overdue (BP-36)")
    @Permission(name = "View Suspense Ageing", code = "VIEW_SUSPENSE_AGEING")
    @GetMapping("/suspense-ageing")
    public ResponseEntity<?> suspenseAgeing(Authentication authentication) {
        return apiResponseUtil.getResponse(suspenseAgeing.report(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Cash-flow statement", description = "Indirect method: profit and balance-sheet changes as operating, investing and financing flows, "
            + "reconciled to cash and cash equivalents (BP-37). Default: from the start of the year to today")
    @Permission(name = "View Cash Flow Statement", code = "VIEW_CASH_FLOW_STATEMENT")
    @GetMapping("/cash-flow")
    public ResponseEntity<?> cashFlow(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                      @RequestParam(required = false) UUID orgUnitId,
                                      @RequestParam(required = false) Book book,
                                      Authentication authentication) {
        return apiResponseUtil.getResponse(reportService.cashFlow(from, to, orgUnitId, book, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "The three books", description = "Local GAAP basis and the IFRS, local GAAP and regulatory trial balance totals from the one ledger (BP-56 step 1)")
    @Permission(name = "View Books", code = "VIEW_BOOKS")
    @GetMapping("/books")
    public ResponseEntity<?> books(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf, Authentication authentication) {
        AuthContext ctx = ctx(authentication);
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("settings", bookSettings.get(ctx));
        for (Book b : java.util.List.of(Book.IFRS, Book.LOCAL_GAAP, Book.REGULATORY)) {
            var tb = reportService.trialBalance(asOf, null, b, ctx);
            out.put(b.name(), java.util.Map.of("totalDebit", tb.getTotalDebit(), "totalCredit", tb.getTotalCredit(), "balanced", tb.isBalanced(), "accounts", tb.getRows().size()));
        }
        return apiResponseUtil.getResponse(out, ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Change the local GAAP basis", description = "IFRS or REGULATORY with the framework name; a second person approves")
    @Permission(name = "Change Local GAAP Basis", code = "CHANGE_LOCAL_GAAP_BASIS")
    @PutMapping("/books")
    public ResponseEntity<?> changeBooks(@RequestBody tz.com.microfinace.accounting.services.BookSettingsService.Change body, Authentication authentication) {
        return apiResponseUtil.getResponse(bookSettings.request(body, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve or reject the local GAAP change", description = "By someone other than who asked")
    @Permission(name = "Approve Local GAAP Basis", code = "APPROVE_LOCAL_GAAP_BASIS")
    @PostMapping("/books/{decision}")
    public ResponseEntity<?> decideBooks(@PathVariable String decision, Authentication authentication) {
        return apiResponseUtil.getResponse(bookSettings.decide("approve".equals(decision), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
