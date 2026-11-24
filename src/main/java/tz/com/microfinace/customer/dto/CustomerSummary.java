package tz.com.microfinace.customer.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.entities.CustomerType;

import java.util.UUID;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CustomerSummary {
    private UUID id;
    private String customerNo;
    private String displayName;
    private CustomerType type;
    private CustomerStatus status;
    private String kycStatus;
    private UUID branchId;
    private UUID officerId;
    private String phoneMasked;

    public static CustomerSummary from(Customer c) {
        return new CustomerSummary(c.getId(), c.getCustomerNo(), c.getDisplayName(), c.getType(), c.getStatus(), c.getKycStatus(),
                c.getBranchId(), c.getOfficerId(), Masking.phone(c.getPhone()));
    }
}
