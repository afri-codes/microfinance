package tz.com.microfinace.savings.dto;

import tz.com.microfinace.savings.entities.*;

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
public class TransactionResponse {
    private UUID id;
    private String transactionNo;
    private UUID accountId;
    private TransactionType type;
    private Direction direction;
    private BigDecimal amount;
    private Channel channel;
    private LocalDate businessDate;
    private String externalRef;
    private TransactionStatus status;
    private BigDecimal balanceAfter;
    private UUID journalEntryId;
    private UUID parentId;
    private UUID reversalOfId;
    private UUID reversedById;
    private String narration;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private UUID approvedBy;
    private String reviewComment;
    private BigDecimal originalAmount;
    private String originalCurrency;
    private BigDecimal fxRate;
    /** Fees and taxes charged with this transaction. */
    private List<TransactionResponse> charges;

    public static TransactionResponse from(SavingsTransaction t) {
        return new TransactionResponse(t.getId(), t.getTransactionNo(), t.getAccountId(), t.getType(), t.getDirection(), t.getAmount(),
                t.getChannel(), t.getBusinessDate(), t.getExternalRef(), t.getStatus(), t.getBalanceAfter(), t.getJournalEntryId(), t.getParentId(),
                t.getReversalOfId(), t.getReversedById(), t.getNarration(), t.getCreatedBy(), t.getCreatedAt(), t.getApprovedBy(),
                t.getReviewComment(), t.getOriginalAmount(), t.getOriginalCurrency(), t.getFxRate(), null);
    }
}
