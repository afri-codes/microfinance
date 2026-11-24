package tz.com.microfinace.DocumentManagement.services;


import tz.com.microfinace.DocumentManagement.dto.FileDownload;
import tz.com.microfinace.DocumentManagement.dto.FileMetaData;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.DocumentManagement.entities.Upload;
import tz.com.microfinace.auth.services.AuthContext;
import org.springframework.web.multipart.MultipartFile;

/** Files of the caller's own tenant: uploads are stamped with it, downloads only find files of the same tenant. */
public interface FileService {
    Upload uploadMultipartFile(MultipartFile file, String fileDescription, DocumentType documentType, AuthContext ctx);

    Upload uploadFileBase64(String base64Data, String fileDescription, DocumentType documentType, AuthContext ctx);

    FileMetaData downloadFile(FileDownload fileDownload, AuthContext ctx);

    FileMetaData downloadBase64File(String id, AuthContext ctx);

    Upload getFileById(String id, AuthContext ctx);

    FileMetaData downloadBase64FileByName(String fileName, AuthContext ctx);

    FileMetaData downloadFileByName(String fileName, AuthContext ctx);

}
