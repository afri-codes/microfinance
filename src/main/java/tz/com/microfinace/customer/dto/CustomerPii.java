package tz.com.microfinace.customer.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.customer.entities.IdType;

import java.time.LocalDate;
import java.util.UUID;

/** Unmasked personal data; returned only to users with VIEW_CUSTOMER_PII, and every view is logged. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CustomerPii {
    private UUID customerId;
    private IdType idType;
    private String idNumber;
    private String phone;
    private String email;
    private LocalDate dateOfBirth;
}
