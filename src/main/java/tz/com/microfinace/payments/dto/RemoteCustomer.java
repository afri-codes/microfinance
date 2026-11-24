package tz.com.microfinace.payments.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class RemoteCustomer {
    private String name;
    private String phone;
    private String email;
}
