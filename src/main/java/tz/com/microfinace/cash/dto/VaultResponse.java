package tz.com.microfinace.cash.dto;

import tz.com.microfinace.cash.entities.Vault;

import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class VaultResponse {
    private UUID id;
    private UUID branchId;
    private String code;
    private String name;
    private String currency;
    private BigDecimal balance;
    private BigDecimal insuranceLimit;
    /** Above the insurance limit: the excess should be banked. */
    private boolean overInsuranceLimit;
    private boolean active;

    public static VaultResponse from(Vault v) {
        return new VaultResponse(v.getId(), v.getBranchId(), v.getCode(), v.getName(), v.getCurrency(), v.getBalance(), v.getInsuranceLimit(),
                v.getInsuranceLimit() != null && v.getBalance().compareTo(v.getInsuranceLimit()) > 0, v.isActive());
    }
}
