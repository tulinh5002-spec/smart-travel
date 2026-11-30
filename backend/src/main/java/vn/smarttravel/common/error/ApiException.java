package vn.smarttravel.common.error;

import org.springframework.http.HttpStatus;

import java.util.List;

/** Lỗi nghiệp vụ có mã `code` ổn định (xem docs/API.md). */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final List<FieldIssue> errors;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, List.of());
    }

    public ApiException(HttpStatus status, String code, String message, List<FieldIssue> errors) {
        super(message);
        this.status = status;
        this.code = code;
        this.errors = List.copyOf(errors);
    }

    /** 400 VALIDATION_ERROR cho một tham số, kèm `errors:[{field,message}]` theo docs/API.md. */
    public static ApiException invalidField(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Dữ liệu không hợp lệ",
            List.of(new FieldIssue(field, message)));
    }

    public List<FieldIssue> errors() {
        return errors;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
