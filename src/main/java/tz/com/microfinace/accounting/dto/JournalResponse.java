package tz.com.microfinace.accounting.dto;

import tz.com.microfinace.accounting.entities.JournalSource;
import tz.com.microfinace.accounting.entities.JournalStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class JournalResponse {
    private UUID id;
    private String entryNo;
    private LocalDate businessDate;
    private LocalDate valueDate;
    private String description;
    private JournalSource source;
    private String eventType;
    private String sourceEventId;
    private JournalStatus status;
    private String currency;
    private BigDecimal totalDebit;
    private BigDecimal totalCredit;
    private UUID reversalOfId;
    private UUID reversedById;
    private String reason;
    private UUID supportingDocumentId;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private UUID approvedBy;
    private LocalDateTime approvedAt;
    private LocalDateTime postedAt;
    private String reviewComment;
    private List<JournalLineResponse> lines;
    private tz.com.microfinace.accounting.entities.Book book;
}
