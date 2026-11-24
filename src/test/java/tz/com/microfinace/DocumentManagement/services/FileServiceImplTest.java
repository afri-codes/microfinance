package tz.com.microfinace.DocumentManagement.services;

import afriUtils.responses.AfriException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.DocumentManagement.dto.FileMetaData;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.DocumentManagement.entities.Upload;
import tz.com.microfinace.DocumentManagement.repositories.UploadRepository;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.configs.DocumentTypeFolderConfig;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FileServiceImplTest {
    // Smallest valid PNG: signature + IHDR is enough for content detection
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");
    private static final byte[] PDF = "%PDF-1.4\n1 0 obj << >> endobj\ntrailer << >>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @Mock UploadRepository uploadRepository;
    @TempDir Path root;
    DocumentTypeFolderConfig folders = new DocumentTypeFolderConfig();
    FileServiceImpl service;
    private final UUID uploader = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext ctx = new AuthContext(uploader, tenantId, null, "ADMIN");

    @BeforeEach
    void setUp() {
        service = new FileServiceImpl(uploadRepository, folders);
        ReflectionTestUtils.setField(service, "uploadDir", root.toString());
        folders.setPaths(Map.of("NATIONAL_ID_OR_PASSPORT", root.resolve("kyc-ids").toString()));
    }

    @Test
    void storesAnImageUnderAGeneratedNameWithItsDetectedTypeAndUploader() throws Exception {
        when(uploadRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        // The client calls it "id.html"; the content is a PNG, so it is stored as one
        MockMultipartFile file = new MockMultipartFile("file", "id.html", "text/html", PNG);

        Upload upload = service.uploadMultipartFile(file, "Front of ID", DocumentType.NATIONAL_ID_OR_PASSPORT, ctx);

        assertThat(upload.getContentType()).isEqualTo("image/png");
        assertThat(upload.getFileName()).endsWith(".png").doesNotContain("id.html");
        assertThat(upload.getCreatedBy()).isEqualTo(uploader);
        assertThat(upload.getTenantId()).isEqualTo(tenantId);
        assertThat(upload.getKbSize()).isEqualTo(java.math.BigInteger.ONE);
        assertThat(Files.readAllBytes(root.resolve("kyc-ids").resolve(upload.getFileName()))).isEqualTo(PNG);
    }

    @Test
    void rejectsContentThatIsNotPdfImageOrText() {
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> service.uploadMultipartFile(new MockMultipartFile("file", "x.pdf", "application/pdf", html),
                null, DocumentType.OTHER, ctx))
                .isInstanceOf(AfriException.class).hasMessage("Only PDF, PNG, JPEG and plain text files are accepted");
        byte[] zip = {0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00};
        assertThatThrownBy(() -> service.uploadFileBase64(Base64.getEncoder().encodeToString(zip), "x", DocumentType.OTHER, ctx))
                .hasMessage("Only PDF, PNG, JPEG and plain text files are accepted");
        verify(uploadRepository, never()).save(any());
    }

    @Test
    void rejectsInvalidBase64AndEmptyFiles() {
        assertThatThrownBy(() -> service.uploadFileBase64("not base64!!", "x", DocumentType.OTHER, ctx))
                .hasMessage("The file is not valid base64");
        assertThatThrownBy(() -> service.uploadMultipartFile(new MockMultipartFile("file", new byte[0]), null, DocumentType.OTHER, ctx))
                .hasMessage("The file is empty");
    }

    @Test
    void typesWithoutTheirOwnFolderGoToASubFolderOfTheUploadDirectory() {
        assertThat(service.getFolder(DocumentType.LOAN_AGREEMENT)).isEqualTo(root.resolve("loan_agreement").toString());
        assertThat(service.getFolder(DocumentType.NATIONAL_ID_OR_PASSPORT)).isEqualTo(root.resolve("kyc-ids").toString());
    }

    @Test
    void base64UploadDoesNotTouchOtherFilesAndDownloadsBack() {
        ArgumentCaptor<Upload> saved = ArgumentCaptor.forClass(Upload.class);
        when(uploadRepository.save(saved.capture())).thenAnswer(inv -> inv.getArgument(0));

        Upload upload = service.uploadFileBase64(Base64.getEncoder().encodeToString(PDF), "Loan agreement", DocumentType.LOAN_AGREEMENT, ctx);

        verify(uploadRepository, never()).delete(any());
        assertThat(upload.getContentType()).isEqualTo("application/pdf");
        UUID id = UUID.randomUUID();
        when(uploadRepository.findInTenant(id, tenantId)).thenReturn(Optional.of(upload));
        FileMetaData downloaded = service.downloadBase64File(id.toString(), ctx);
        assertThat(downloaded.getBytes()).isEqualTo(PDF);
        assertThat(downloaded.getContentType()).isEqualTo("application/pdf");
        assertThat(downloaded.getFileDescription()).isEqualTo("Loan agreement");
    }

    @Test
    void missingFilesAndBadIdsGiveClearErrors() {
        assertThatThrownBy(() -> service.downloadBase64File("not-a-uuid", ctx)).hasMessage("Invalid file id");
        UUID id = UUID.randomUUID();
        when(uploadRepository.findInTenant(id, tenantId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.downloadBase64File(id.toString(), ctx)).hasMessage("Could not find specified file for download");
    }

    @Test
    void anotherInstitutionCannotFindTheFileByIdOrName() {
        when(uploadRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        Upload upload = service.uploadFileBase64(Base64.getEncoder().encodeToString(PDF), "ID", DocumentType.NATIONAL_ID_OR_PASSPORT, ctx);
        UUID id = UUID.randomUUID();
        AuthContext otherInstitution = new AuthContext(UUID.randomUUID(), UUID.randomUUID(), null, "ADMIN");
        // The repository only matches within the caller's tenant; the service must pass the caller's tenant, never the file's
        when(uploadRepository.findInTenant(id, otherInstitution.tenantId())).thenReturn(Optional.empty());
        when(uploadRepository.findByFileNameInTenant(upload.getFileName(), otherInstitution.tenantId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.downloadBase64File(id.toString(), otherInstitution)).hasMessage("Could not find specified file for download");
        assertThatThrownBy(() -> service.downloadFileByName(upload.getFileName(), otherInstitution)).hasMessage("Could not find specified file for download");
        verify(uploadRepository, never()).findById(any());
    }
}
