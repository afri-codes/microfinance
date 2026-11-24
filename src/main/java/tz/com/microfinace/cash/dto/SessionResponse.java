package tz.com.microfinace.cash.dto;

import tz.com.microfinace.cash.entities.SessionStatus;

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
public class SessionResponse {
    private UUID id;
    private UUID tillId;
    private String tillCode;
    private UUID tellerUserId;
    private LocalDate businessDate;
    private String currency;
    private SessionStatus status;
    private BigDecimal cashIn;
    private BigDecimal cashOut;
    private BigDecimal expectedBalance;
    /** Holding more than the till limit: return the excess before taking more cash in. */
    private boolean overTillLimit;
    private BigDecimal countedBalance;
    private BigDecimal variance;
    private LocalDateTime countedAt;
    private UUID closedBy;
    private LocalDateTime closedAt;
    private String closeComment;
    /** Filled on the single-session view. */
    private List<MovementResponse> movements;
}
