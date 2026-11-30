package vn.smarttravel.common.error;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import vn.smarttravel.itinerary.engine.EngineExceptions.BudgetTooLowException;
import vn.smarttravel.itinerary.engine.EngineExceptions.TripValidationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    public static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(status.getReasonPhrase());
        pd.setProperty("code", code);
        return pd;
    }

    /** Ghi ProblemDetail trực tiếp (dùng cho entry point / access-denied handler của Spring Security). */
    public static void write(ObjectMapper mapper, HttpServletResponse res, HttpStatus status, String code, String detail)
        throws IOException {
        res.setStatus(status.value());
        res.setContentType("application/problem+json;charset=UTF-8");
        mapper.writeValue(res.getOutputStream(), problem(status, code, detail));
    }

    @ExceptionHandler(ApiException.class)
    ProblemDetail api(ApiException e) {
        ProblemDetail pd = problem(e.status(), e.code(), e.getMessage());
        if (!e.errors().isEmpty()) pd.setProperty("errors", e.errors());
        return pd;
    }

    @ExceptionHandler(TripValidationException.class)
    ProblemDetail tripInvalid(TripValidationException e) {
        ProblemDetail pd = problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Dữ liệu không hợp lệ");
        pd.setProperty("errors", List.of(new FieldIssue(e.field(), e.getMessage())));
        return pd;
    }

    /** 422 `BUDGET_TOO_LOW {minBudgetVnd}` theo docs/API.md. */
    @ExceptionHandler(BudgetTooLowException.class)
    ProblemDetail budgetTooLow(BudgetTooLowException e) {
        ProblemDetail pd = problem(HttpStatus.UNPROCESSABLE_CONTENT, "BUDGET_TOO_LOW", "Ngân sách quá thấp cho chuyến đi này");
        pd.setProperty("minBudgetVnd", e.minBudgetVnd());
        return pd;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail invalid(MethodArgumentNotValidException e) {
        // Theo docs/API.md: errors = [{field, message}]
        List<FieldIssue> errors = e.getBindingResult().getFieldErrors().stream()
            .map(f -> new FieldIssue(f.getField(), f.getDefaultMessage()))
            .toList();
        ProblemDetail pd = problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Dữ liệu không hợp lệ");
        pd.setProperty("errors", errors);
        return pd;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail unreadable(HttpMessageNotReadableException e) {
        // Body chunked đọc quá trần (RequestSizeConfig): báo 413 như khi Content-Length vượt trần
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (c instanceof BodyTooLargeException) {
                return problem(HttpStatus.CONTENT_TOO_LARGE, codeFor(HttpStatus.CONTENT_TOO_LARGE), "Nội dung yêu cầu quá lớn");
            }
        }
        return problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Nội dung yêu cầu không đọc được");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail typeMismatch(MethodArgumentTypeMismatchException e) {
        ProblemDetail pd = problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Tham số không hợp lệ");
        pd.setProperty("errors", List.of(new FieldIssue(e.getName(), "Sai kiểu dữ liệu")));
        return pd;
    }

    // Để Spring Security xử lý (entry point / access-denied handler) thay vì rơi vào handler chung.
    @ExceptionHandler({AuthenticationException.class, AccessDeniedException.class})
    void security(Exception e) throws Exception {
        throw e;
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ProblemDetail notFound(NoResourceFoundException e, HttpServletRequest req) {
        return problem(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy tài nguyên");
    }

    /** Tomcat không giải mã được query string (vd `%e0` không phải UTF-8): lỗi phía client. */
    @ExceptionHandler(org.apache.tomcat.util.http.InvalidParameterException.class)
    ProblemDetail undecodableParameter(org.apache.tomcat.util.http.InvalidParameterException e) {
        // Form POST vượt `server.tomcat.max-http-form-post-size` (Tomcat tự đọc body, kể cả chunked) → 413 như trần body
        if (e.getErrorCode() == HttpStatus.CONTENT_TOO_LARGE.value()) {
            return problem(HttpStatus.CONTENT_TOO_LARGE, codeFor(HttpStatus.CONTENT_TOO_LARGE), "Nội dung yêu cầu quá lớn");
        }
        return problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Tham số phải được mã hoá UTF-8");
    }

    /**
     * Lưới an toàn: lỗi MVC chuẩn (405, 415, thiếu tham số…) giữ status và header (vd `Allow`) của nó; mọi lỗi khác là
     * 500 INTERNAL_ERROR. Lỗi bảo mật/nghiệp vụ bị bọc (AOP, proxy…) được xử lý theo nguyên nhân bên trong.
     */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e) throws Exception {
        int depth = 0;
        for (Throwable c = e.getCause(); c != null && depth < 10; c = c.getCause(), depth++) {
            // Ném lại để ExceptionTranslationFilter của Spring Security tìm thấy trong chuỗi cause → 401/403.
            if (c instanceof AuthenticationException || c instanceof AccessDeniedException) throw e;
            if (c instanceof ApiException api) {
                ProblemDetail pd = api(api);
                return ResponseEntity.status(pd.getStatus()).body(pd);
            }
        }
        if (e instanceof ErrorResponse er) {
            HttpStatus status = statusOf(er.getStatusCode().value());
            return ResponseEntity.status(status).headers(er.getHeaders())
                .body(problem(status, codeFor(status), detailFor(status)));
        }
        log.error("Lỗi không xử lý", e);
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        return ResponseEntity.status(status).body(problem(status, codeFor(status), detailFor(status)));
    }

    /** Status chuẩn gần nhất; mã không chuẩn (vd 499) quy về 400 hoặc 500. */
    public static HttpStatus statusOf(int value) {
        HttpStatus s = HttpStatus.resolve(value);
        if (s != null) return s;
        return value >= 400 && value < 500 ? HttpStatus.BAD_REQUEST : HttpStatus.INTERNAL_SERVER_ERROR;
    }

    /** Mã `code` (docs/API.md) cho lỗi chung không mang mã nghiệp vụ. */
    public static String codeFor(HttpStatus status) {
        return switch (status) {
            case BAD_REQUEST -> "VALIDATION_ERROR";
            case UNAUTHORIZED -> "UNAUTHORIZED";
            case FORBIDDEN -> "FORBIDDEN";
            case NOT_FOUND -> "NOT_FOUND";
            case TOO_MANY_REQUESTS -> "RATE_LIMITED";
            default -> status.is4xxClientError() ? "BAD_REQUEST" : "INTERNAL_ERROR";
        };
    }

    /** Thông điệp tiếng Việt chung (không lộ chi tiết nội bộ). */
    public static String detailFor(HttpStatus status) {
        return switch (status) {
            case BAD_REQUEST -> "Yêu cầu không hợp lệ";
            case UNAUTHORIZED -> "Cần đăng nhập";
            case FORBIDDEN -> "Bạn không có quyền thực hiện thao tác này";
            case NOT_FOUND -> "Không tìm thấy tài nguyên";
            case METHOD_NOT_ALLOWED -> "Phương thức HTTP không được hỗ trợ";
            case NOT_ACCEPTABLE -> "Không trả được định dạng được yêu cầu";
            case UNSUPPORTED_MEDIA_TYPE -> "Kiểu nội dung không được hỗ trợ";
            case TOO_MANY_REQUESTS -> "Quá nhiều yêu cầu, vui lòng thử lại sau";
            default -> status.is4xxClientError() ? "Yêu cầu không hợp lệ" : "Lỗi hệ thống, vui lòng thử lại sau";
        };
    }
}
