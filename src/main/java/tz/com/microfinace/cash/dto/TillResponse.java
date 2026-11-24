package tz.com.microfinace.cash.dto;

import tz.com.microfinace.cash.entities.Till;
import tz.com.microfinace.cash.entities.TillStatus;

import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TillResponse {
    private UUID id;
    private UUID branchId;
    private UUID vaultId;
    private String code;
    private String name;
    private String currency;
    private UUID tellerUserId;
    private BigDecimal tillLimit;
    private BigDecimal transactionLimit;
    private TillStatus status;
    /** The open (or counted) session, if any. */
    private UUID currentSessionId;

    public static TillResponse from(Till t, UUID currentSessionId) {
        return new TillResponse(t.getId(), t.getBranchId(), t.getVaultId(), t.getCode(), t.getName(), t.getCurrency(), t.getTellerUserId(),
                t.getTillLimit(), t.getTransactionLimit(), t.getStatus(), currentSessionId);
    }
}
