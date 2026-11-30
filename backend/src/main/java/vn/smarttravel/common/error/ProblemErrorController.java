package vn.smarttravel.common.error;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * Thay trang lỗi mặc định của Spring Boot: lỗi bị chuyển tới /error (từ filter, container…) cũng trả ProblemDetail
 * có `code` như mọi lỗi khác (docs/API.md). Gọi trực tiếp /error vẫn bị Spring Security chặn (chỉ dispatch ERROR
 * được phép).
 */
@RestController
public class ProblemErrorController implements ErrorController {

    // Không đặt `produces`: client gửi Accept: text/html vẫn phải nhận được lỗi (không thành 406 lồng nhau).
    @RequestMapping("${spring.web.error.path:/error}")
    public ResponseEntity<ProblemDetail> error(HttpServletRequest req) {
        Object code = req.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        HttpStatus status = GlobalExceptionHandler.statusOf(code instanceof Integer i ? i : 500);
        ProblemDetail pd = GlobalExceptionHandler.problem(status, GlobalExceptionHandler.codeFor(status),
            GlobalExceptionHandler.detailFor(status));
        // `instance` là đường dẫn gốc gây lỗi, không phải "/error".
        if (req.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) instanceof String uri && !uri.isEmpty()) {
            try {
                pd.setInstance(URI.create(uri));
            } catch (IllegalArgumentException ignored) {
                // URI gốc không hợp lệ: bỏ trống instance.
            }
        }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(pd);
    }
}
