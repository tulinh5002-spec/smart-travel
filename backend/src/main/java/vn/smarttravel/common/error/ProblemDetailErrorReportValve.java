package vn.smarttravel.common.error;

import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ErrorReportValve;
import org.springframework.http.HttpStatus;

import java.io.IOException;
import java.io.Writer;

/**
 * Thay trang lỗi HTML mặc định của Tomcat (lỗi bị chặn trước khi vào ứng dụng: URI sai như `%2F`, `%ZZ`, ký tự
 * không hợp lệ trong query…) bằng ProblemDetail JSON có `code`, và không lộ tên/phiên bản server.
 * Lỗi do ứng dụng trả (đã có body) không bị đụng tới.
 */
public class ProblemDetailErrorReportValve extends ErrorReportValve {

    public ProblemDetailErrorReportValve() {
        setShowReport(false);
        setShowServerInfo(false);
    }

    @Override
    protected void report(Request request, Response response, Throwable throwable) {
        int statusCode = response.getStatus();
        // Giống ErrorReportValve: chỉ xử lý lỗi chưa có nội dung và chưa được báo.
        if (statusCode < 400 || response.getContentWritten() > 0 || !response.setErrorReported()) return;
        HttpStatus status = GlobalExceptionHandler.statusOf(statusCode);
        String json = "{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase() + "\",\"status\":" + statusCode
            + ",\"detail\":\"" + GlobalExceptionHandler.detailFor(status) + "\",\"code\":\""
            + GlobalExceptionHandler.codeFor(status) + "\"}";
        try {
            response.setContentType("application/problem+json");
            response.setCharacterEncoding("UTF-8");
            // Cùng header bảo mật như phản hồi đi qua Spring Security (lỗi này không qua Spring).
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader("Cache-Control", "no-store");
            Writer writer = response.getReporter();
            if (writer != null) {
                writer.write(json);
                response.finishResponse();
            }
        } catch (IOException | IllegalStateException e) {
            // Không ghi được (client đã đóng kết nối…): bỏ qua như ErrorReportValve.
        }
    }
}
