package tz.com.microfinace.customer.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** The updated customer, plus the change request when identity fields wait for approval (otherwise null). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CustomerUpdateResult {
    private CustomerDetail customer;
    private ChangeRequestResponse pendingChange;
}
