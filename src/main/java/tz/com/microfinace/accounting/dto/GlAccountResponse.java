package tz.com.microfinace.accounting.dto;

import tz.com.microfinace.accounting.entities.*;

import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class GlAccountResponse {
    private UUID id;
    private String code;
    private String name;
    private AccountType type;
    private UUID parentId;
    private boolean header;
    private String currency;
    private AccountStatus status;
    private SystemAccount systemAccount;
    private String description;
    /** Filled in the tree view only. */
    private List<GlAccountResponse> children;

    public static GlAccountResponse from(GlAccount a) {
        return new GlAccountResponse(a.getId(), a.getCode(), a.getName(), a.getType(), a.getParentId(), a.isHeader(), a.getCurrency(),
                a.getStatus(), a.getSystemAccount(), a.getDescription(), null);
    }
}
