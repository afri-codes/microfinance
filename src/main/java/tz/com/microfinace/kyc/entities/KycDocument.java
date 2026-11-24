package tz.com.microfinace.kyc.entities;

import tz.com.microfinace.keySecrets.services.Sealing;
import tz.com.microfinace.keySecrets.services.PersonalDataHolder;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;

import java.time.LocalDate;
import java.util.UUID;

/** A document attached to a KYC profile. The file itself is stored by DocumentManagement. */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "kyc_documents")
public class KycDocument extends BaseEntity<UUID> implements PersonalDataHolder {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "kyc_profile_id", nullable = false)
    private KycProfile profile;
    @Enumerated(EnumType.STRING)
    @Column(name = "doc_type", nullable = false)
    private DocumentType docType;
    /** Upload id from DocumentManagement (same institution). */
    @Column(name = "file_id", nullable = false)
    private UUID fileId;
    @Column(name = "document_number", length = 60)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyDocumentNumber;
    @Column(name = "document_number_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String documentNumberEnc;
    @Column(name = "issue_date")
    private LocalDate issueDate;
    @Column(name = "expiry_date")
    private LocalDate expiryDate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DocumentStatus status;
    @Column(name = "review_note", length = 500)
    private String reviewNote;

    public KycDocument(KycProfile profile, DocumentType docType, UUID fileId, String documentNumber, LocalDate issueDate, LocalDate expiryDate,
                       DocumentStatus status, String reviewNote) {
        this.profile = profile; // first: the number is encrypted with the profile's institution key
        this.docType = docType;
        this.fileId = fileId;
        this.issueDate = issueDate;
        this.expiryDate = expiryDate;
        this.status = status;
        this.reviewNote = reviewNote;
        setDocumentNumber(documentNumber);
    }

    // ---------------------------------------------------------------- encrypted personal data (BP-52)

    public String getDocumentNumber() {
        return documentNumberEnc != null ? Sealing.open("kyc.documentNumber", documentNumberEnc) : legacyDocumentNumber;
    }

    public void setDocumentNumber(String value) {
        documentNumberEnc = Sealing.seal(profile.getTenantId(), "kyc.documentNumber", value);
        legacyDocumentNumber = documentNumberEnc == null ? value : null;
    }

    @Override
    public boolean hasPlaintextPersonalData() {
        return legacyDocumentNumber != null;
    }

    @Override
    public void encryptPersonalData() {
        setDocumentNumber(getDocumentNumber());
    }
}
