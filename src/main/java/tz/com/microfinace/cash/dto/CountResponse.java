package tz.com.microfinace.cash.dto;

import tz.com.microfinace.cash.entities.CashCount;
import tz.com.microfinace.cash.entities.CountLine;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CountResponse {
    private UUID id;
    private UUID tillSessionId;
    private UUID vaultId;
    private boolean surprise;
    private BigDecimal expected;
    private BigDecimal counted;
    private BigDecimal variance;
    private String comment;
    private List<CountLine> lines;
    private UUID countedBy;
    private LocalDateTime countedAt;
    /** OPEN or RESOLVED for a surprise count that did not agree. */
    private String investigation;
    private String finding;
    private UUID resolvedBy;

    public static CountResponse from(CashCount c) {
        return new CountResponse(c.getId(), c.getTillSessionId(), c.getVaultId(), c.isSurprise(), c.getExpected(), c.getCounted(), c.getVariance(),
                c.getComment(), c.getLines(), c.getCreatedBy(), c.getCreatedAt(), c.getInvestigation(), c.getFinding(), c.getResolvedBy());
    }
}
