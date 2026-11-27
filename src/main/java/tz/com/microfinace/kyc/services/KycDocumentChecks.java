package tz.com.microfinace.kyc.services;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tz.com.microfinace.DocumentManagement.dto.FileDownload;
import tz.com.microfinace.DocumentManagement.dto.FileMetaData;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.kyc.entities.CheckResult;
import tz.com.microfinace.kyc.entities.CheckType;
import tz.com.microfinace.kyc.entities.KycDocument;
import tz.com.microfinace.kyc.entities.KycProfile;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;

/**
 * Automated document checks (BP-08 steps 1 and 3), each through a vendor reached over HTTPS:
 * <ul>
 *   <li>OCR ({@code kyc.ocr.url}): fields read from the ID document image are compared with what was typed (ID number,
 *       names, date of birth); any mismatch fails the check with the fields named.</li>
 *   <li>Face match and liveness ({@code kyc.biometric.url}): the customer's photo against the ID document's photo.</li>
 * </ul>
 * A check whose vendor is not configured, or does not answer, is recorded UNAVAILABLE so the KYC officer checks by eye.
 */
@Slf4j
@Component
public class KycDocumentChecks {
    public record Check(CheckType type, String provider, CheckResult result, BigDecimal score, String note) {
    }

    private final KycVendorClient client;
    private final FileService fileService;
    private final String ocrUrl, ocrKey, biometricUrl, biometricKey;
    private final BigDecimal faceThreshold;

    public KycDocumentChecks(KycVendorClient client, FileService fileService, @Value("${kyc.ocr.url:}") String ocrUrl, @Value("${kyc.ocr.api-key:}") String ocrKey,
                             @Value("${kyc.biometric.url:}") String biometricUrl, @Value("${kyc.biometric.api-key:}") String biometricKey,
                             @Value("${kyc.biometric.face-match-threshold:0.80}") BigDecimal faceThreshold) {
        this.client = client;
        this.fileService = fileService;
        this.ocrUrl = ocrUrl;
        this.ocrKey = ocrKey;
        this.biometricUrl = biometricUrl;
        this.biometricKey = biometricKey;
        this.faceThreshold = faceThreshold;
    }

    public List<Check> run(KycProfile profile, CustomerKycView customer, AuthContext ctx) {
        List<Check> out = new ArrayList<>();
        Optional<KycDocument> id = document(profile, DocumentType.NATIONAL_ID_OR_PASSPORT);
        Optional<KycDocument> photo = document(profile, DocumentType.PASSPORT_PHOTO);
        if (id.isEmpty()) return out;
        out.add(ocr(id.get(), customer, ctx));
        if (photo.isPresent()) out.addAll(biometric(id.get(), photo.get(), ctx));
        return out;
    }

    Check ocr(KycDocument id, CustomerKycView c, AuthContext ctx) {
        if (blank(ocrUrl)) return new Check(CheckType.OCR, "NONE", CheckResult.UNAVAILABLE, null, "No OCR service configured: compare the document by eye");
        try {
            JsonNode r = client.post(ocrUrl, ocrKey, Map.of("image", base64(id, ctx), "documentType", "ID"));
            return compare(r.path("fields"), c);
        } catch (RuntimeException e) {
            log.warn("OCR of KYC document failed: {}", e.getMessage());
            return new Check(CheckType.OCR, "OCR", CheckResult.UNAVAILABLE, null, "OCR service unavailable: compare by eye");
        }
    }

    /** Typed data against what the document says; names are compared without case, accents or spacing. */
    static Check compare(JsonNode fields, CustomerKycView c) {
        List<String> mismatches = new ArrayList<>();
        compare(mismatches, "ID number", fields.path("idNumber").asText(""), c.idNumber());
        compare(mismatches, "first name", fields.path("firstName").asText(""), c.firstName());
        compare(mismatches, "last name", fields.path("lastName").asText(""), c.lastName());
        compare(mismatches, "date of birth", fields.path("dateOfBirth").asText(""), c.dateOfBirth() == null ? null : c.dateOfBirth().toString());
        return mismatches.isEmpty() ? new Check(CheckType.OCR, "OCR", CheckResult.PASSED, null, "Document matches the typed data")
                : new Check(CheckType.OCR, "OCR", CheckResult.FAILED, null, "Document differs from the typed data: " + String.join(", ", mismatches));
    }

    private static void compare(List<String> out, String label, String read, String typed) {
        if (read.isBlank() || typed == null || typed.isBlank()) return; // not on the document, or not asked
        if (!normal(read).equals(normal(typed))) out.add(label);
    }

    List<Check> biometric(KycDocument id, KycDocument photo, AuthContext ctx) {
        if (blank(biometricUrl)) {
            String note = "No face-match service configured: compare the photo with the document by eye";
            return List.of(new Check(CheckType.FACE_MATCH, "NONE", CheckResult.UNAVAILABLE, null, note),
                    new Check(CheckType.LIVENESS, "NONE", CheckResult.UNAVAILABLE, null, note));
        }
        try {
            JsonNode r = client.post(biometricUrl, biometricKey, Map.of("selfie", base64(photo, ctx), "document", base64(id, ctx)));
            BigDecimal score = new BigDecimal(r.path("matchScore").asText("0"));
            boolean live = r.path("live").asBoolean(false);
            return List.of(new Check(CheckType.FACE_MATCH, "BIOMETRIC", score.compareTo(faceThreshold) >= 0 ? CheckResult.PASSED : CheckResult.FAILED, score,
                            "Match score " + score.toPlainString() + " (threshold " + faceThreshold.toPlainString() + ")"),
                    new Check(CheckType.LIVENESS, "BIOMETRIC", live ? CheckResult.PASSED : CheckResult.FAILED, null, live ? "Live person" : "Liveness not shown"));
        } catch (RuntimeException e) {
            log.warn("Face match failed: {}", e.getMessage());
            return List.of(new Check(CheckType.FACE_MATCH, "BIOMETRIC", CheckResult.UNAVAILABLE, null, "Face-match service unavailable: compare by eye"));
        }
    }

    private String base64(KycDocument d, AuthContext ctx) {
        FileDownload req = new FileDownload();
        req.setFileId(d.getFileId().toString());
        FileMetaData f = fileService.downloadFile(req, ctx);
        if (f == null) throw new IllegalStateException("document file not found");
        return f.getBase64() != null ? f.getBase64() : Base64.getEncoder().encodeToString(f.getBytes());
    }

    private static Optional<KycDocument> document(KycProfile p, DocumentType type) {
        return p.getDocuments().stream().filter(d -> d.getDocType() == type && d.getFileId() != null).reduce((a, b) -> b);
    }

    static String normal(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
