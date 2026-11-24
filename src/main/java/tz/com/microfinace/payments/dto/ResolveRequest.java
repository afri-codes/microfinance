package tz.com.microfinace.payments.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ResolveRequest {
    /** Loan number or savings account number to post the money to instead. */
    @NotBlank @Size(max = 40)
    private String reference;
    @Size(max = 500)
    private String comment;
}
