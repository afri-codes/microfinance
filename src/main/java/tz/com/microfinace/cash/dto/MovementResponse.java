package tz.com.microfinace.cash.dto;

import tz.com.microfinace.cash.entities.CashMovement;
import tz.com.microfinace.cash.entities.MovementStatus;
import tz.com.microfinace.cash.entities.MovementType;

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
public class MovementResponse {
    private UUID id;
    private String movementNo;
    private MovementType type;
    private BigDecimal amount;
    private String currency;
    private UUID branchId;
    private UUID vaultId;
    private UUID tillSessionId;
    private UUID toVaultId;
    private MovementStatus status;
    private LocalDate businessDate;
    private String reference;
    private String narration;
    private UUID initiatedBy;
    private LocalDateTime initiatedAt;
    private UUID confirmedBy;
    private LocalDateTime confirmedAt;
    private UUID journalEntryId;

    public static MovementResponse from(CashMovement m) {
        return new MovementResponse(m.getId(), m.getMovementNo(), m.getType(), m.getAmount(), m.getCurrency(), m.getBranchId(), m.getVaultId(),
                m.getTillSessionId(), m.getToVaultId(), m.getStatus(), m.getBusinessDate(), m.getReference(), m.getNarration(), m.getCreatedBy(),
                m.getCreatedAt(), m.getConfirmedBy(), m.getConfirmedAt(), m.getJournalEntryId());
    }
}
