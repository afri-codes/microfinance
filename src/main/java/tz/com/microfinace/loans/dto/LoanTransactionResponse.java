package tz.com.microfinace.loans.dto;

import tz.com.microfinace.loans.entities.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class LoanTransactionResponse {
    private UUID id;
    private String transactionNo;
    private UUID loanId;
    private LoanTransactionType type;
    private BigDecimal amount;
    private BigDecimal principalPart;
    private BigDecimal interestPart;
    private BigDecimal feePart;
    private BigDecimal penaltyPart;
    private Channel channel;
    private LocalDate businessDate;
    private String externalRef;
    private LoanTransactionStatus status;
    private UUID journalEntryId;
    private UUID reversalOfId;
    private String narration;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private UUID reversalRequestedBy;
    private String reversalReason;

    public static LoanTransactionResponse from(LoanTransaction t) {
        return new LoanTransactionResponse(t.getId(), t.getTransactionNo(), t.getLoanId(), t.getType(), t.getAmount(), t.getPrincipalPart(),
                t.getInterestPart(), t.getFeePart(), t.getPenaltyPart(), t.getChannel(), t.getBusinessDate(), t.getExternalRef(), t.getStatus(),
                t.getJournalEntryId(), t.getReversalOfId(), t.getNarration(), t.getCreatedBy(), t.getCreatedAt(), t.getReversalRequestedBy(),
                t.getReversalReason());
    }
}
