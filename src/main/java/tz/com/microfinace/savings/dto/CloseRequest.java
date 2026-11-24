package tz.com.microfinace.savings.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import tz.com.microfinace.savings.entities.Channel;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Close an account: interest is credited, fees charged and the rest paid out. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CloseRequest {
    @NotBlank
    @Size(max = 500)
    private String reason;
    /** How the remaining balance is paid out; default CASH. */
    private Channel payoutChannel;
    @Size(max = 100)
    private String externalRef;
}
