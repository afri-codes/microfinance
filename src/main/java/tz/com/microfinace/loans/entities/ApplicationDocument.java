package tz.com.microfinace.loans.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;

import java.util.UUID;

/** An uploaded file for the product's document checklist. */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class ApplicationDocument {
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "document_type", nullable = false)
    private DocumentType type;
    @NotNull
    @Column(name = "upload_id", nullable = false)
    private UUID uploadId;
}
