package tz.com.microfinace.loans.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tz.com.microfinace.loans.entities.Channel;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class DisbursementRequest {
    @NotNull
    private Channel channel;
    /** Mobile money or bank reference; required for those channels. */
    @Size(max = 100)
    private String reference;
}
