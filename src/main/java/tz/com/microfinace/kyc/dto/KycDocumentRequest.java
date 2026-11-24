package tz.com.microfinace.kyc.dto;

import jakarta.validation.constraints.*;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;

import java.time.LocalDate;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Attach an uploaded file to the customer's KYC. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class KycDocumentRequest {
    @NotNull
    private DocumentType docType;
    /** Upload id from POST /api/file-upload/uploads (your institution's file). */
    @NotNull
    private UUID fileId;
    @Size(max = 60)
    private String documentNumber;
    @PastOrPresent
    private LocalDate issueDate;
    private LocalDate expiryDate;
}
