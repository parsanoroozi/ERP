package com.erp.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.Map;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {
    private ResponseEntity<Map<String, String>> body(HttpStatus s, String m) {
        return ResponseEntity.status(s).body(Map.of("message", m));
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Map<String, String>> api(ApiException e) { return body(e.getStatus(), e.getMessage()); }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Map<String, String>> denied(AccessDeniedException e) { return body(HttpStatus.FORBIDDEN, "به این بخش دسترسی ندارید"); }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, String>> integrity(DataIntegrityViolationException e) {
        String m = e.getMostSpecificCause().getMessage();
        log.warn("constraint: {}", m);
        if (m != null && m.contains("duplicate key")) return body(HttpStatus.CONFLICT, "این مقدار قبلاً ثبت شده است");
        if (m != null && m.contains("foreign key")) return body(HttpStatus.CONFLICT, "این رکورد در جای دیگری استفاده شده یا مرجع آن معتبر نیست");
        if (m != null && m.contains("not-null")) return body(HttpStatus.BAD_REQUEST, "یکی از فیلدهای الزامی خالی است");
        return body(HttpStatus.BAD_REQUEST, "اطلاعات ارسالی معتبر نیست");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, String>> unreadable(HttpMessageNotReadableException e) { return body(HttpStatus.BAD_REQUEST, "اطلاعات ارسالی معتبر نیست"); }

    @ExceptionHandler({java.time.format.DateTimeParseException.class, NumberFormatException.class, ClassCastException.class})
    ResponseEntity<Map<String, String>> badValue(RuntimeException e) { return body(HttpStatus.BAD_REQUEST, "یکی از مقدارهای واردشده معتبر نیست"); }

    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    ResponseEntity<Map<String, String>> noFile(Exception e) { return body(HttpStatus.NOT_FOUND, "پیدا نشد"); }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<Map<String, String>> tooBig(MaxUploadSizeExceededException e) { return body(HttpStatus.PAYLOAD_TOO_LARGE, "حجم فایل بیشتر از حد مجاز است"); }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<Map<String, String>> data(DataAccessException e) {
        log.error("database error", e);
        return body(HttpStatus.BAD_REQUEST, "اطلاعات ارسالی معتبر نیست");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, String>> other(Exception e) {
        log.error("unexpected error", e);
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "خطای داخلی سیستم");
    }
}
