package tz.com.microfinace.DocumentManagement.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import tz.com.microfinace.DocumentManagement.dto.FileDownload;
import tz.com.microfinace.DocumentManagement.dto.FileMetaData;
import tz.com.microfinace.DocumentManagement.entities.Upload;
import tz.com.microfinace.DocumentManagement.repositories.UploadRepository;
import tz.com.microfinace.DocumentManagement.services.utils.Utils;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.configs.DocumentTypeFolderConfig;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.tika.Tika;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;


@Service
@RequiredArgsConstructor
@Slf4j
public class FileServiceImpl implements FileService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.common.PlanAllowance planAllowance;

    /** File types accepted, by content type detected from the bytes (never trusted from the client or file name). */
    static final Map<String, String> ALLOWED_TYPES = Map.of(
            "application/pdf", "pdf",
            "image/png", "png",
            "image/jpeg", "jpeg",
            "text/plain", "txt");
    private static final Tika TIKA = new Tika();

    private final UploadRepository uploadRepository;
    private final DocumentTypeFolderConfig documentTypeFolderConfig;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private VirusScanner virusScanner;
    @Value("${file.upload-dir}")
    private String uploadDir;

    @Override
    @Transactional
    public Upload uploadFileBase64(String base64Data, String fileDescription, DocumentType documentType, AuthContext ctx) {
        byte[] data;
        try {
            data = Base64.getDecoder().decode(base64Data.trim());
        } catch (IllegalArgumentException e) {
            throw new AfriException("The file is not valid base64", ResponseEnum.VALIDATION_ERROR);
        }
        return store(data, fileDescription, documentType, ctx);
    }

    @Override
    @Transactional
    public Upload uploadMultipartFile(MultipartFile file, String fileDescription, DocumentType documentType, AuthContext ctx) {
        if (file == null || file.isEmpty()) {
            throw new AfriException("The file is empty", ResponseEnum.VALIDATION_ERROR);
        }
        try {
            return store(file.getBytes(), fileDescription == null ? file.getOriginalFilename() : fileDescription, documentType, ctx);
        } catch (IOException e) {
            throw new AfriException("Could not read the uploaded file", ResponseEnum.FAILED);
        }
    }

    /** Checks the content, writes it under a generated name in the type's folder, and records it. */
    private Upload store(byte[] data, String fileDescription, DocumentType documentType, AuthContext ctx) {
        if (planAllowance != null && ctx.tenantId() != null) planAllowance.requireRoom(ctx.tenantId(), tz.com.microfinace.common.PlanAllowance.Resource.STORAGE_MB, (data.length + 1048575L) / 1048576L); // BP-02
        if (documentType == null) {
            throw new AfriException("Document type must be provided", ResponseEnum.VALIDATION_ERROR);
        }
        if (data.length == 0) {
            throw new AfriException("The file is empty", ResponseEnum.VALIDATION_ERROR);
        }
        String contentType = TIKA.detect(data);
        String extension = ALLOWED_TYPES.get(contentType);
        if (extension == null) {
            log.warn("Rejected upload of type {} ({} bytes)", contentType, data.length);
            throw new AfriException("Only PDF, PNG, JPEG and plain text files are accepted", ResponseEnum.VALIDATION_ERROR);
        }
        if (virusScanner != null) virusScanner.check(data); // BP-42
        String folder = getFolder(documentType);
        checkOrCreateFolder(folder);
        String savedFileName = Utils.generateUniqueFileName(extension);
        Path target = Paths.get(folder, savedFileName);
        try {
            Files.write(target, data);
        } catch (IOException e) {
            log.error("Could not write {}: {}", target, e.getMessage());
            throw new AfriException("Could not save the file on the server", ResponseEnum.FAILED);
        }
        Upload upload = new Upload();
        upload.setFileName(savedFileName);
        upload.setFileDescription(fileDescription);
        upload.setFileType(documentType);
        upload.setContentType(contentType);
        upload.setKbSize(BigInteger.valueOf((data.length + 1023) / 1024));
        upload.setTenantId(ctx.tenantId());
        upload.setCreatedBy(ctx.userId());
        Upload saved = uploadRepository.save(upload);
        log.info("Stored {} as {} ({} KB) for tenant {}", documentType, savedFileName, upload.getKbSize(), ctx.tenantId());
        return saved;
    }

    @Override
    public FileMetaData downloadFile(FileDownload fileDownload, AuthContext ctx) {
        return doDownLoad(getFileById(fileDownload.getFileId(), ctx));
    }

    @Override
    public FileMetaData downloadFileByName(String fileName, AuthContext ctx) {
        return doDownLoad(getFileByName(fileName, ctx));
    }

    @Override
    public FileMetaData downloadBase64File(String id, AuthContext ctx) {
        return doDownLoad(getFileById(id, ctx));
    }

    @Override
    public FileMetaData downloadBase64FileByName(String fileName, AuthContext ctx) {
        return doDownLoad(getFileByName(fileName, ctx));
    }

    @Override
    public Upload getFileById(String id, AuthContext ctx) {
        try {
            // Another tenant's file is "not found": its existence is not revealed
            return uploadRepository.findInTenant(UUID.fromString(id), ctx.tenantId()).orElse(null);
        } catch (IllegalArgumentException e) {
            throw new AfriException("Invalid file id", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private Upload getFileByName(String fileName, AuthContext ctx) {
        return uploadRepository.findByFileNameInTenant(fileName, ctx.tenantId()).orElse(null);
    }

    /** Folder from file.upload.paths.&lt;TYPE&gt;, then file.upload.paths.DEFAULT, then file.upload-dir/&lt;type&gt;. */
    String getFolder(DocumentType documentType) {
        Map<String, String> paths = documentTypeFolderConfig.getPaths();
        String path = paths == null ? null : paths.getOrDefault(documentType.name(), paths.get("DEFAULT"));
        if (path == null || path.isBlank()) {
            if (uploadDir == null || uploadDir.isBlank()) {
                throw new AfriException("Destination folder for " + documentType.name() + " is not properly configured");
            }
            path = Paths.get(uploadDir, documentType.name().toLowerCase(Locale.ROOT)).toString();
        }
        return path;
    }

    private void checkOrCreateFolder(String folderPath) {
        File folder = new File(folderPath);
        // Create it on first use (e.g. a fresh container); a missing folder is not a configuration error
        if (!folder.exists()) {
            if (folder.mkdirs()) {
                log.info("Created upload folder {}", folderPath);
            } else {
                log.error("Upload folder {} does not exist and could not be created (check the path, the volume mount "
                        + "and permissions for the user running the app)", folderPath);
                throw new AfriException("Upload folder is not available on the server");
            }
        }
        if (!folder.isDirectory() || !folder.canWrite()) {
            log.error("Upload folder {} is not a writable directory for the user running the app", folderPath);
            throw new AfriException("Upload folder is not writable on the server");
        }
    }

    private FileMetaData doDownLoad(Upload upload) {
        if (upload == null) throw new AfriException("Could not find specified file for download", ResponseEnum.NOT_FOUND);
        Path filePath = Paths.get(getFolder(upload.getFileType()), upload.getFileName());
        try {
            byte[] bytes = Files.readAllBytes(filePath);
            String contentType = upload.getContentType() != null ? upload.getContentType() : TIKA.detect(bytes);
            FileMetaData downloadable = new FileMetaData(Base64.getEncoder().encodeToString(bytes), contentType, upload.getFileName());
            downloadable.setFileDescription(upload.getFileDescription());
            downloadable.setBytes(bytes);
            return downloadable;
        } catch (NoSuchFileException e) {
            log.error("File {} is recorded but missing on disk at {}", upload.getId(), filePath);
            throw new AfriException("No Such File", ResponseEnum.NOT_FOUND);
        } catch (IOException e) {
            log.error("Could not read {}: {}", filePath, e.getMessage());
            throw new AfriException("Could not read the file on the server", ResponseEnum.FAILED);
        }
    }
}
