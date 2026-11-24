package tz.com.microfinace.common.configs;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns an over-limit upload into 413 with the afriUtils error envelope. Runs before afriUtils' generic handler,
 * which would otherwise report it as an unexplained failure.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
public class UploadLimitExceptionHandler {
    @Value("${spring.servlet.multipart.max-file-size:15MB}")
    private DataSize maxFileSize;
    @Value("${spring.servlet.multipart.max-request-size:160MB}")
    private DataSize maxRequestSize;

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> tooLarge(MaxUploadSizeExceededException e) {
        log.warn("Upload rejected: {}", e.getMessage());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "FAILED");
        body.put("trxnId", null);
        body.put("statusCode", 5002); // VALIDATION_ERROR
        body.put("message", "Each image must be " + maxFileSize.toMegabytes() + " MB or smaller (at most "
                + maxRequestSize.toMegabytes() + " MB per upload)");
        body.put("data", null);
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(body);
    }
}
