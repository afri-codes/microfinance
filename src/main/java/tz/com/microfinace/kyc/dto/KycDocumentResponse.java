package tz.com.microfinace.kyc.dto;

import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.kyc.entities.DocumentStatus;
import tz.com.microfinace.kyc.entities.KycDocument;

import java.time.LocalDate;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class KycDocumentResponse {
    private UUID id;
    private DocumentType docType;
    private UUID fileId;
    private String documentNumber;
    private LocalDate issueDate;
    private LocalDate expiryDate;
    private DocumentStatus status;
    private String reviewNote;

    public static KycDocumentResponse from(KycDocument d) {
        return new KycDocumentResponse(d.getId(), d.getDocType(), d.getFileId(), d.getDocumentNumber(), d.getIssueDate(),
                d.getExpiryDate(), d.getStatus(), d.getReviewNote());
    }
}
