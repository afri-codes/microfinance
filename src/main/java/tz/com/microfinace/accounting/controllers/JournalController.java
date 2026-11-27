package tz.com.microfinace.accounting.controllers;

import tz.com.microfinace.auth.services.RequiresStepUp;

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
import tz.com.microfinace.auth.services.AuthContext;

import java.time.LocalDate;
import java.util.UUID;

/** Journals: automatic postings, manual journals and reversals (BP-36, FR-FIN-06). */
@Tag(name = "Journal Controller", description = "Manual journals and reversals with maker-checker")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/journals")
public class JournalController {
    private final JournalService journalService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Search journals", description = "By status, source and business date")
    @Permission(name = "View Journals", code = "VIEW_JOURNALS")
    @GetMapping
    public ResponseEntity<?> getJournals(@RequestParam(required = false) JournalStatus status,
                                         @RequestParam(required = false) JournalSource source,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size,
                                         Authentication authentication) {
        return apiResponseUtil.getResponse(journalService.getJournals(status, source, from, to, PageRequest.of(page, Math.min(size, 100)), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Journal with its lines")
    @Permission(name = "View Journal", code = "VIEW_JOURNAL")
    @GetMapping("/{id}")
    public ResponseEntity<?> getJournal(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(journalService.getJournal(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Prepare a manual journal", description = "Maker step; posted when a different user approves")
    @Permission(name = "Create Manual Journal", code = "CREATE_MANUAL_JOURNAL")
    @PostMapping
    public ResponseEntity<?> createManualJournal(@RequestBody @Valid ManualJournalRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(journalService.createManualJournal(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve and post", description = "Checker step for manual journals and reversals; never the maker")
    @Permission(name = "Approve Journal", code = "APPROVE_JOURNAL")
    @PostMapping("/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, @RequestBody(required = false) @Valid CommentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(journalService.approve(id, request == null ? null : request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject")
    @Permission(name = "Reject Journal", code = "REJECT_JOURNAL")
    @PostMapping("/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable UUID id, @RequestBody @Valid CommentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(journalService.reject(id, request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request a reversal", description = "A mirror entry dated today; posted when a different user approves")
    @RequiresStepUp
    @Permission(name = "Reverse Journal", code = "REVERSE_JOURNAL")
    @PostMapping("/{id}/reverse")
    public ResponseEntity<?> reverse(@PathVariable UUID id, @RequestBody @Valid ReasonRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(journalService.requestReversal(id, request.getReason(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
