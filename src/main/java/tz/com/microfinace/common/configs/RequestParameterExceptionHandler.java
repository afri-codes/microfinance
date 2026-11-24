package tz.com.microfinace.common.configs;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A query/path parameter of the wrong type (status=BOGUS, a malformed date or id) is the caller's mistake: answer 400
 * with what is expected, in the afriUtils envelope, instead of afriUtils' generic 500 with a Java conversion message.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestParameterExceptionHandler {

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> badParameter(MethodArgumentTypeMismatchException e) {
        Class<?> type = e.getRequiredType();
        String expected;
        if (type != null && type.isEnum()) {
            expected = "one of " + Arrays.stream(type.getEnumConstants()).map(Object::toString).collect(Collectors.joining(", "));
        } else if (type == LocalDate.class) {
            expected = "a date as yyyy-MM-dd";
        } else if (type == LocalDateTime.class) {
            expected = "a date-time as yyyy-MM-ddTHH:mm:ss";
        } else if (type == UUID.class) {
            expected = "a valid id (UUID)";
        } else {
            expected = "a valid " + (type == null ? "value" : type.getSimpleName());
        }
        return badRequest("Invalid value '" + e.getValue() + "' for '" + e.getName() + "': expected " + expected);
    }

    /** A required query parameter left out (e.g. period) is also the caller's mistake, not a server error. */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Map<String, Object>> missingParameter(MissingServletRequestParameterException e) {
        return badRequest("Give the '" + e.getParameterName() + "' parameter (" + e.getParameterType() + ")");
    }

    private static ResponseEntity<Map<String, Object>> badRequest(String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "FAILED");
        body.put("trxnId", null);
        body.put("statusCode", 5002); // VALIDATION_ERROR
        body.put("message", message);
        body.put("data", null);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }
}
