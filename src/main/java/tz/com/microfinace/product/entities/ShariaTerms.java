package tz.com.microfinace.product.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.util.UUID;

/** Islamic product terms (BP-67): the contract it is sold under and the Sharia board's approval of this version. */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class ShariaTerms {
    @Enumerated(EnumType.STRING)
    @Column(name = "islamic_contract", length = 20)
    private IslamicContractType contractType;
    /** The Sharia board resolution approving this version; publishing is blocked without it (FR-PRD-09). */
    @Column(name = "sharia_approval_ref", length = 100)
    private String approvalRef;
    @Column(name = "sharia_approved_on")
    private LocalDate approvedOn;
    /** The signed resolution or fatwa. */
    @Column(name = "sharia_approval_file_id")
    private UUID approvalFileId;
}
