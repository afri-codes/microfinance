package tz.com.microfinace.accounting.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.dto.ManualJournalRequest;
import tz.com.microfinace.accounting.entities.JournalEntry;
import tz.com.microfinace.accounting.entities.JournalSource;
import tz.com.microfinace.accounting.entities.JournalStatus;
import tz.com.microfinace.accounting.repositories.JournalEntryRepository;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static tz.com.microfinace.accounting.services.ChartServiceImpl.BEGINNING;
import static tz.com.microfinace.accounting.services.ChartServiceImpl.requireTenant;

@Service
@Slf4j
@RequiredArgsConstructor
public class JournalServiceImpl implements JournalService {
    private final Ledger ledger;
    private final JournalEntryRepository entryRepository;

    @Override
    @Transactional(readOnly = true)
    public Page<JournalResponse> getJournals(JournalStatus status, JournalSource source, LocalDate from, LocalDate to, Pageable pageable,
                                             AuthContext ctx) {
        return entryRepository.search(requireTenant(ctx), status, source, from == null ? BEGINNING : from,
                to == null ? LocalDate.of(9999, 12, 31) : to, pageable).map(ledger::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public JournalResponse getJournal(UUID journalId, AuthContext ctx) {
        return ledger.toResponse(find(journalId, ctx));
    }

    @Override
    @Transactional
    public JournalResponse createManualJournal(ManualJournalRequest request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate date = request.getBusinessDate() == null ? LocalDate.now() : request.getBusinessDate();
        if (date.isAfter(LocalDate.now())) {
            throw new AfriException("A journal cannot be dated in the future", ResponseEnum.VALIDATION_ERROR);
        }
        JournalEntry entry = ledger.create(new Ledger.EntryInput(tenantId, JournalSource.MANUAL, "MANUAL", null, date,
                request.getDescription().trim(), request.getCurrency(),
                request.getLines().stream().map(l -> new Ledger.LineInput(l.getAccountCode(), l.getOrgUnitId(), l.getDebit(), l.getCredit(),
                        l.getProductId(), l.getCustomerId(), l.getNarration())).toList(),
                null, null, request.getSupportingDocumentId(), request.getBook()), JournalStatus.PENDING_APPROVAL, ctx.userId());
        log.info("Manual journal {} prepared by {}", entry.getEntryNo(), ctx.userId());
        return ledger.toResponse(entry);
    }

    @Override
    @Transactional
    public JournalResponse approve(UUID journalId, String comment, AuthContext ctx) {
        JournalEntry entry = findPending(journalId, ctx);
        AccessChangeRequest.requireDifferent(entry.getCreatedBy(), ctx.userId());
        entry.setReviewComment(blankToNull(comment));
        ledger.postPending(entry, ctx.userId());
        if (entry.getReversalOfId() != null) {
            JournalEntry original = entryRepository.findById(entry.getReversalOfId()).orElseThrow();
            original.setReversedById(entry.getId());
            entryRepository.save(original);
        }
        log.info("Journal {} approved and posted by {}", entry.getEntryNo(), ctx.userId());
        return ledger.toResponse(entry);
    }

    @Override
    @Transactional
    public JournalResponse reject(UUID journalId, String comment, AuthContext ctx) {
        JournalEntry entry = findPending(journalId, ctx);
        AccessChangeRequest.requireDifferent(entry.getCreatedBy(), ctx.userId());
        if (comment == null || comment.isBlank()) {
            throw new AfriException("Say why the journal is rejected", ResponseEnum.VALIDATION_ERROR);
        }
        entry.setStatus(JournalStatus.REJECTED);
        entry.setReviewComment(comment.trim());
        entry.setApprovedBy(ctx.userId());
        entryRepository.save(entry);
        return ledger.toResponse(entry);
    }

    @Override
    @Transactional
    public JournalResponse requestReversal(UUID journalId, String reason, AuthContext ctx) {
        JournalEntry original = find(journalId, ctx);
        if (original.getStatus() != JournalStatus.POSTED) {
            throw new AfriException("Only a posted journal can be reversed", ResponseEnum.VALIDATION_ERROR);
        }
        if (original.getSource() == JournalSource.YEAR_END) {
            throw new AfriException("The year-end entry is undone by reopening the period", ResponseEnum.VALIDATION_ERROR);
        }
        if (original.getReversedById() != null
                || entryRepository.existsByReversalOfIdAndStatusIn(original.getId(), EnumSet.of(JournalStatus.PENDING_APPROVAL, JournalStatus.POSTED))) {
            throw new AfriException(original.getEntryNo() + " is already reversed or has a reversal waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        if (reason == null || reason.isBlank()) {
            throw new AfriException("Give the reason for the reversal", ResponseEnum.VALIDATION_ERROR);
        }
        List<Ledger.LineInput> mirror = ledger.linesOf(original).stream()
                .map(l -> l.mirrored(null))
                .toList();
        JournalEntry reversal = ledger.create(new Ledger.EntryInput(original.getTenantId(), JournalSource.REVERSAL, original.getEventType(), null,
                LocalDate.now(), "Reversal of " + original.getEntryNo() + ": " + reason.trim(), original.getCurrency(), mirror,
                original.getId(), reason.trim(), null, original.getBook()), JournalStatus.PENDING_APPROVAL, ctx.userId());
        log.info("Reversal {} of {} requested by {}", reversal.getEntryNo(), original.getEntryNo(), ctx.userId());
        return ledger.toResponse(reversal);
    }

    private JournalEntry findPending(UUID journalId, AuthContext ctx) {
        JournalEntry entry = find(journalId, ctx);
        if (entry.getStatus() != JournalStatus.PENDING_APPROVAL) {
            throw new AfriException(entry.getEntryNo() + " is " + entry.getStatus() + ", not waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        return entry;
    }

    private JournalEntry find(UUID journalId, AuthContext ctx) {
        return entryRepository.findByIdAndTenantId(journalId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Journal not found", ResponseEnum.NOT_FOUND));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
