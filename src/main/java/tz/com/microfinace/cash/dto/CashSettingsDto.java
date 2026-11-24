package tz.com.microfinace.cash.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Ledger accounts of vaults, tills, bank, cash in transit, teller shortages and cash overages. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CashSettingsDto {
    @NotBlank @Size(max = 40)
    private String vaultAccountCode;
    @NotBlank @Size(max = 40)
    private String tillAccountCode;
    @NotBlank @Size(max = 40)
    private String bankAccountCode;
    @NotBlank @Size(max = 40)
    private String transitAccountCode;
    @NotBlank @Size(max = 40)
    private String shortageAccountCode;
    @NotBlank @Size(max = 40)
    private String overageAccountCode;
    /** Two custodians open and close each vault day; left out keeps the current choice. */
    private Boolean vaultCustody;
}
