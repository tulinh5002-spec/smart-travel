package vn.smarttravel.common.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;
import vn.smarttravel.common.error.BodyTooLargeException;
import vn.smarttravel.common.error.GlobalExceptionHandler;

import java.io.IOException;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Giới hạn kích thước body request (trừ multipart). Mặc định Jackson nhận chuỗi tới 100 triệu ký tự, Tomcat không
 * giới hạn body JSON và `maxPostSize` chỉ áp cho form POST: vài request ~90 MB song song làm JVM hết heap (đã tái hiện,
 * cả với /auth/login chưa đăng nhập).
 * <ul>
 *   <li>`Content-Length` vượt ngưỡng → 413 ngay, không đọc body.</li>
 *   <li>Không có Content-Length (chunked): bọc input stream, đọc quá ngưỡng thì ném {@link BodyTooLargeException}
 *       → handler trả 413. Chặn ở tầng servlet nên áp cho mọi Content-Type, không phụ thuộc Jackson
 *       (mapper dùng chung cho seed/client HTTP không bị giới hạn theo).</li>
 * </ul>
 * Chạy ngay SAU Spring Security: CorsFilter đã ghi header CORS (413 vẫn đọc được từ origin khác), và request chưa đăng
 * nhập tới endpoint cần đăng nhập bị 401 mà không đọc body. `FormContentFilter` (chạy trước Security, đọc hết body
 * form PUT/PATCH/DELETE không giới hạn) đã tắt trong application.yml.
 */
@Configuration
public class RequestSizeConfig {

    /** Body lớn nhất (byte). Review ≤ 1000 ký tự; form admin địa điểm sau này cũng nằm trong ngưỡng này. */
    public static final int MAX_BODY_BYTES = 64 * 1024;

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> bodySizeFilter(ObjectMapper mapper,
                                                                SecurityFilterProperties security) {
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
                if (isMultipart(req)) {
                    chain.doFilter(req, res);
                    return;
                }
                if (req.getContentLengthLong() > MAX_BODY_BYTES) {
                    tooLarge(mapper, res);
                    return;
                }
                chain.doFilter(new LimitedBodyRequest(req), res);
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> reg = new FilterRegistrationBean<>(filter);
        reg.addUrlPatterns("/api/*");
        reg.setOrder(security.getOrder() + 1);
        return reg;
    }

    public static void tooLarge(ObjectMapper mapper, HttpServletResponse res) throws IOException {
        GlobalExceptionHandler.write(mapper, res, HttpStatus.CONTENT_TOO_LARGE,
            GlobalExceptionHandler.codeFor(HttpStatus.CONTENT_TOO_LARGE), "Nội dung yêu cầu quá lớn");
    }

    /** Upload ảnh (multipart) có giới hạn riêng của Spring (`spring.servlet.multipart.*`). */
    private static boolean isMultipart(HttpServletRequest req) {
        String ct = req.getContentType();
        return ct != null && ct.toLowerCase(Locale.ROOT).startsWith("multipart/");
    }

    /** Request có input stream/reader đếm byte, quá ngưỡng thì ném {@link BodyTooLargeException}. */
    static final class LimitedBodyRequest extends HttpServletRequestWrapper {
        private ServletInputStream stream;
        private BufferedReader reader;

        LimitedBodyRequest(HttpServletRequest req) {
            super(req);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (stream == null) stream = new LimitedStream(super.getInputStream());
            return stream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            if (reader == null) {
                String enc = getCharacterEncoding();
                Charset cs = enc == null ? StandardCharsets.UTF_8 : Charset.forName(enc);
                reader = new BufferedReader(new InputStreamReader(getInputStream(), cs));
            }
            return reader;
        }
    }

    static final class LimitedStream extends ServletInputStream {
        private final ServletInputStream in;
        private long count;

        LimitedStream(ServletInputStream in) {
            this.in = in;
        }

        private void add(long n) throws BodyTooLargeException {
            if (n > 0 && (count += n) > MAX_BODY_BYTES) throw new BodyTooLargeException(MAX_BODY_BYTES);
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b >= 0) add(1);
            return b;
        }

        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            int n = in.read(buf, off, len);
            add(n);
            return n;
        }

        @Override
        public boolean isFinished() {
            return in.isFinished();
        }

        @Override
        public boolean isReady() {
            return in.isReady();
        }

        @Override
        public void setReadListener(ReadListener listener) {
            in.setReadListener(listener);
        }
        // skip() mặc định của InputStream đọc qua read(byte[],…) nên vẫn được đếm.
    }
}
