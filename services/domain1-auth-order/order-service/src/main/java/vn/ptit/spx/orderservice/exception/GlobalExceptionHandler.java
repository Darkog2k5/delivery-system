package vn.ptit.spx.orderservice.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.ptit.spx.orderservice.common.ApiResponse;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleApiException(ApiException ex) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("errorCode", ex.getErrorCode());
        if (ex.getField() != null) {
            data.put("field", ex.getField());
        }
        return ResponseEntity.status(ex.getStatus())
                .body(ApiResponse.error(ex.getStatus().value(), ex.getMessage(), data));
    }

    /** UC07: file CSV có dòng lỗi -> 400 kèm danh sách lỗi theo từng dòng. */
    @ExceptionHandler(vn.ptit.spx.orderservice.service.TemplateBulkService.BulkValidationException.class)
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleBulk(
            vn.ptit.spx.orderservice.service.TemplateBulkService.BulkValidationException ex) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("errorCode", "ERR_BULK_INVALID");
        data.put("totalRows", ex.getResult().totalRows());
        data.put("validRows", ex.getResult().validRows());
        data.put("errors", ex.getResult().errors());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(HttpStatus.BAD_REQUEST.value(), ex.getMessage(), data));
    }

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleUnreadable(Exception ex) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("errorCode", "ERR_MALFORMED_REQUEST");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(HttpStatus.BAD_REQUEST.value(), "Dữ liệu gửi lên không đúng định dạng JSON", data));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleValidation(MethodArgumentNotValidException ex) {
        FieldError firstError = ex.getBindingResult().getFieldErrors().stream().findFirst().orElse(null);
        String message = firstError != null ? firstError.getDefaultMessage() : "Dữ liệu đầu vào không hợp lệ";
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("errorCode", "ERR_VALIDATION");
        if (firstError != null) {
            data.put("field", firstError.getField());
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(HttpStatus.BAD_REQUEST.value(), message, data));
    }
}
