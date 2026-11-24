package tz.com.microfinace.accounting.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.entities.JournalEntry;
import tz.com.microfinace.accounting.entities.JournalSource;
import tz.com.microfinace.accounting.entities.JournalStatus;
import tz.com.microfinace.accounting.repositories.JournalEntryRepository;

import java.time.LocalDate;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class PostingServiceImpl implements PostingService {
    private final Ledger ledger;
    private final JournalEntryRepository entryRepository;

    @Override
    @Transactional
    public JournalResponse post(Posting p) {
        if (p.tenantId() == null || p.sourceEventId() == null || p.sourceEventId().isBlank() || p.businessDate() == null) {
            throw new AfriException("A posting needs the institution, a source event id and a business date", ResponseEnum.VALIDATION_ERROR);
        }
        JournalEntry existing = entryRepository.findByTenantIdAndSourceEventId(p.tenantId(), p.sourceEventId()).orElse(null);
        if (existing != null) {
            log.info("Event {} already posted as {}", p.sourceEventId(), existing.getEntryNo());
            return ledger.toResponse(existing);
        }
        JournalEntry entry = ledger.create(new Ledger.EntryInput(p.tenantId(), JournalSource.SYSTEM, p.eventType(), p.sourceEventId(),
                p.businessDate(), p.description(), p.currency(),
                p.lines().stream().map(l -> new Ledger.LineInput(l.accountCode(), l.orgUnitId(), l.debit(), l.credit(), l.productId(),
                        l.customerId(), l.narration(), l.currency(), l.baseDebit(), l.baseCredit(), l.taxBase())).toList(),
                null, null, null, p.book()), JournalStatus.POSTED, p.actorId());
        return ledger.toResponse(entry);
    }

    @Override
    @Transactional
    public JournalResponse reverse(UUID tenantId, UUID journalEntryId, String sourceEventId, LocalDate businessDate, String reason, UUID actorId) {
        JournalEntry existing = entryRepository.findByTenantIdAndSourceEventId(tenantId, sourceEventId).orElse(null);
        if (existing != null) {
            return ledger.toResponse(existing);
        }
        JournalEntry original = entryRepository.findByIdAndTenantId(journalEntryId, tenantId)
                .orElseThrow(() -> new AfriException("Journal not found", ResponseEnum.NOT_FOUND));
        if (original.getSource() != JournalSource.SYSTEM || original.getStatus() != JournalStatus.POSTED || original.getReversedById() != null) {
            throw new AfriException("Only a posted, unreversed automatic entry can be reversed this way", ResponseEnum.VALIDATION_ERROR);
        }
        JournalEntry reversal = ledger.create(new Ledger.EntryInput(tenantId, JournalSource.REVERSAL, original.getEventType() + "_REVERSED",
                sourceEventId, businessDate, "Reversal of " + original.getEntryNo() + ": " + reason, original.getCurrency(),
                ledger.linesOf(original).stream().map(l -> l.mirrored(null)).toList(),
                original.getId(), reason, null, original.getBook()), JournalStatus.POSTED, actorId);
        original.setReversedById(reversal.getId());
        entryRepository.save(original);
        return ledger.toResponse(reversal);
    }

    @Override
    @Transactional
    public JournalResponse submitForApproval(Posting p) {
        JournalEntry existing = entryRepository.findByTenantIdAndSourceEventId(p.tenantId(), p.sourceEventId()).orElse(null);
        if (existing != null) {
            return ledger.toResponse(existing);
        }
        JournalEntry entry = ledger.create(new Ledger.EntryInput(p.tenantId(), JournalSource.SYSTEM, p.eventType(), p.sourceEventId(),
                p.businessDate(), p.description(), p.currency(),
                p.lines().stream().map(l -> new Ledger.LineInput(l.accountCode(), l.orgUnitId(), l.debit(), l.credit(), l.productId(),
                        l.customerId(), l.narration(), l.currency(), l.baseDebit(), l.baseCredit(), l.taxBase())).toList(),
                null, null, null, p.book()), JournalStatus.PENDING_APPROVAL, p.actorId());
        return ledger.toResponse(entry);
    }
}
