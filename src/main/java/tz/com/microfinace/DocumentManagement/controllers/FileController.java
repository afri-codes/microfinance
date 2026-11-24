package tz.com.microfinace.DocumentManagement.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import tz.com.microfinace.DocumentManagement.dto.FileDownload;
import tz.com.microfinace.DocumentManagement.dto.FileMetaData;
import tz.com.microfinace.DocumentManagement.dto.FileUpload;
import tz.com.microfinace.DocumentManagement.entities.Upload;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.auth.services.AuthContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;

/** Documents of the caller's own institution. Every endpoint needs a signed-in user. */
@Tag(name = "File Controller", description = "Upload and download documents (PDF, PNG, JPEG, plain text) of your institution")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/file-upload")
public class FileController {
    private final FileService fileService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Upload a file (multipart)")
    @Permission(name = "Upload File", code = "UPLOAD_FILE")
    @PostMapping("/uploads")
    public ResponseEntity<?> uploadFile(@RequestParam("file") MultipartFile file,
                                        @RequestParam("documentType") DocumentType documentType,
                                        @RequestParam(value = "description", required = false) String description,
                                        Authentication authentication) {
        Upload uploadedFile = fileService.uploadMultipartFile(file, description, documentType, ctx(authentication));
        return apiResponseUtil.getResponse(uploadedFile, ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Upload a base64 file (form fields)")
    @Permission(name = "Upload Base64 File Form", code = "UPLOAD_BASE64_FILE_FORM")
    @PostMapping("/uploads/base64/multipart")
    public ResponseEntity<?> uploadFileBase64Multipart(@RequestParam("base64File") String base64Data,
                                                       @RequestParam(value = "description", required = false) String description,
                                                       @RequestParam("documentType") DocumentType documentType,
                                                       Authentication authentication) {
        Upload uploadedFile = fileService.uploadFileBase64(base64Data, description, documentType, ctx(authentication));
        return apiResponseUtil.getResponse(uploadedFile, ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Upload a base64 portal document (JSON)")
    @Permission(name = "Upload Base64 File", code = "UPLOAD_BASE64_FILE")
    @PostMapping("/uploads/base64")
    public ResponseEntity<?> uploadFileBase64(@RequestBody @Valid FileUpload upload, Authentication authentication) {
        Upload uploadedFile = fileService.uploadFileBase64(upload.getBase64File(), "portalDocs", DocumentType.PORTAL_DOCUMENTS,
                ctx(authentication));
        return apiResponseUtil.getResponse(uploadedFile, ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Download a file by id")
    @Permission(name = "Download File", code = "DOWNLOAD_FILE")
    @GetMapping("/download/file")
    public ResponseEntity<InputStreamResource> downloadFile(@RequestBody @Valid FileDownload upload, Authentication authentication) {
        return asAttachment(fileService.downloadFile(upload, ctx(authentication)));
    }

    @Operation(summary = "Download a file by id as base64")
    @Permission(name = "Download Base64 File", code = "DOWNLOAD_BASE64_FILE")
    @GetMapping("/download/base64/{id}")
    public ResponseEntity<?> downloadBase64File(@PathVariable String id, Authentication authentication) {
        FileMetaData fileMetaData = fileService.downloadBase64File(id, ctx(authentication));
        return apiResponseUtil.getResponse(fileMetaData);
    }

    @Operation(summary = "Download a file by stored name as base64")
    @Permission(name = "Download Base64 File By Name", code = "DOWNLOAD_BASE64_FILE_BY_NAME")
    @GetMapping("/download/base64/names/{fileName}")
    public ResponseEntity<?> downloadBase64FileByName(@PathVariable String fileName, Authentication authentication) {
        FileMetaData fileMetaData = fileService.downloadBase64FileByName(fileName, ctx(authentication));
        return apiResponseUtil.getResponse(fileMetaData);
    }

    @Operation(summary = "Download a file by stored name")
    @Permission(name = "Download File By Name", code = "DOWNLOAD_FILE_BY_NAME")
    @GetMapping("/download/names/{fileName}")
    public ResponseEntity<InputStreamResource> downloadFileByName(@PathVariable String fileName, Authentication authentication) {
        return asAttachment(fileService.downloadFileByName(fileName, ctx(authentication)));
    }

    private static ResponseEntity<InputStreamResource> asAttachment(FileMetaData fileMetaData) {
        if (fileMetaData.getBytes() == null) {
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        }
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileMetaData.getFileName() + "\"");
        headers.setContentType(MediaType.parseMediaType(fileMetaData.getContentType()));
        return new ResponseEntity<>(new InputStreamResource(new ByteArrayInputStream(fileMetaData.getBytes())), headers, HttpStatus.OK);
    }

    /** Signed-in user and tenant; anonymous calls are refused (AUTH_ERROR). */
    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
