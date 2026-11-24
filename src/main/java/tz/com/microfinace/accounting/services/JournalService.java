package tz.com.microfinace.accounting.services;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.dto.ManualJournalRequest;
import tz.com.microfinace.accounting.entities.JournalSource;
import tz.com.microfinace.accounting.entities.JournalStatus;
import tz.com.microfinace.auth.services.AuthContext;

import java.time.LocalDate;
import java.util.UUID;

/** Manual journals and reversals (BP-36, FR-FIN-06): prepared by one user, posted when a different user approves. */
public interface JournalService {

    Page<JournalResponse> getJournals(JournalStatus status, JournalSource source, LocalDate from, LocalDate to, Pageable pageable, AuthContext ctx);

    JournalResponse getJournal(UUID journalId, AuthContext ctx);

    /** Maker step: checked now, posted on approval. */
    JournalResponse createManualJournal(ManualJournalRequest request, AuthContext ctx);

    /** Checker step for a manual journal or a reversal; never the maker. */
    JournalResponse approve(UUID journalId, String comment, AuthContext ctx);

    JournalResponse reject(UUID journalId, String comment, AuthContext ctx);

    /** Maker step: a mirror entry dated today, referencing the original; posted entries are never deleted. */
    JournalResponse requestReversal(UUID journalId, String reason, AuthContext ctx);
}
