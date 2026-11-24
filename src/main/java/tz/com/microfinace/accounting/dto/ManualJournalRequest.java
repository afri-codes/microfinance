package tz.com.microfinace.accounting.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** An accountant's journal (accruals, corrections, inter-branch, opening balances); posted when a different user approves it. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ManualJournalRequest {
    /** Accounting date in an open period, not in the future; default today. */
    private LocalDate businessDate;
    @NotBlank
    @Size(max = 500)
    private String description;
    /** Default: the institution's base currency. */
    @Pattern(regexp = "[A-Z]{3}", message = "Use an ISO 4217 code, e.g. TZS")
    private String currency;
    /** Uploaded file supporting the entry (invoice, board minute ...). */
    private UUID supportingDocumentId;
    @NotNull
    @Size(min = 2, max = 200)
    private List<@Valid JournalLineRequest> lines;
    /** Empty = every book; IFRS or REGULATORY for an adjustment that belongs to one book only. */
    private tz.com.microfinace.accounting.entities.Book book;

    public ManualJournalRequest(LocalDate businessDate, String description, String currency, UUID supportingDocumentId, List<JournalLineRequest> lines) {
        this(businessDate, description, currency, supportingDocumentId, lines, null);
    }
}
