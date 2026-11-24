package tz.com.microfinace.customer.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** An existing customer that looks like the one being created. Details are masked. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class DuplicateMatch {
    public enum MatchedOn { ID_NUMBER, PHONE, EMAIL }

    private UUID customerId;
    private String customerNo;
    private String displayName;
    private String phoneMasked;
    private MatchedOn matchedOn;
    /** True for an ID number match: the new customer cannot be created. */
    private boolean blocking;
}
