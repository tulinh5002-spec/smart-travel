package vn.smarttravel.common.error;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Chạy qua Tomcat thật (MockMvc không có ERROR dispatch, firewall, giải mã query của container) để giữ các hành vi:
 * lỗi ngoài MVC vẫn ra ProblemDetail có `code` đúng status, và mở dispatch ERROR không làm lộ endpoint nào.
 */
@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class, ErrorHandlingHttpIT.BoomFilterConfig.class})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ErrorHandlingHttpIT {

    /** Filter chỉ dùng cho test: ném lỗi ngoài MVC (sau Spring Security) để đi qua dispatch ERROR tới /error. */
    @TestConfiguration(proxyBeanMethods = false)
    static class BoomFilterConfig {
        static final String PATH = "/api/v1/places/boom-from-filter";

        @Bean
        FilterRegistrationBean<OncePerRequestFilter> boomFilter() {
            var reg = new FilterRegistrationBean<OncePerRequestFilter>(new OncePerRequestFilter() {
                @Override
                protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) {
                    throw new IllegalStateException("internal-secret-detail");
                }
            });
            reg.addUrlPatterns(PATH);
            reg.setOrder(Ordered.LOWEST_PRECEDENCE);
            return reg;
        }
    }

    @Value("${local.server.port}") int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> send(String method, String rawPath) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + rawPath))
            .method(method, HttpRequest.BodyPublishers.noBody()).build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    /** Phản hồi HTTP/1.1 thô (status, header, body đã bỏ chunked). */
    record RawResponse(int status, java.util.Map<String, String> headers, String body) {
        String header(String name) {
            return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name))
                .map(java.util.Map.Entry::getValue).findFirst().orElse("");
        }
    }

    /** Gửi URL thô qua socket: java.net.URI không cho tạo URI chứa `%ZZ` hay `|`. */
    private RawResponse sendRaw(String rawPath) throws Exception {
        try (var socket = new java.net.Socket("localhost", port)) {
            // Server không đóng kết nối thì báo lỗi sau 5 s thay vì chờ hết keep-alive timeout.
            socket.setSoTimeout(5000);
            var out = socket.getOutputStream();
            out.write(("GET " + rawPath + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            out.flush();
            byte[] all = socket.getInputStream().readAllBytes();
            String raw = new String(all, java.nio.charset.StandardCharsets.ISO_8859_1);
            int split = raw.indexOf("\r\n\r\n");
            assertThat(split).as("Phản hồi không có phần ngăn header/body: %s", raw).isPositive();
            String[] head = raw.substring(0, split).split("\r\n");
            var headers = new java.util.LinkedHashMap<String, String>();
            for (int k = 1; k < head.length; k++) {
                int c = head[k].indexOf(':');
                headers.put(head[k].substring(0, c).trim(), head[k].substring(c + 1).trim());
            }
            byte[] body = java.util.Arrays.copyOfRange(all, split + 4, all.length);
            if (headers.entrySet().stream().anyMatch(e -> e.getKey().equalsIgnoreCase("Transfer-Encoding")
                    && e.getValue().equalsIgnoreCase("chunked"))) {
                body = dechunk(body);
            }
            return new RawResponse(Integer.parseInt(head[0].split(" ")[1]), headers,
                new String(body, java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private static byte[] dechunk(byte[] in) {
        var out = new java.io.ByteArrayOutputStream();
        int pos = 0;
        while (true) {
            int eol = pos;
            while (!(in[eol] == '\r' && in[eol + 1] == '\n')) eol++;
            int len = Integer.parseInt(new String(in, pos, eol - pos, java.nio.charset.StandardCharsets.ISO_8859_1).trim(), 16);
            if (len == 0) return out.toByteArray();
            out.write(in, eol + 2, len);
            pos = eol + 2 + len + 2;
        }
    }

    private static void assertProblem(HttpResponse<String> res, int status, String code) {
        assertThat(res.statusCode()).as(res.body()).isEqualTo(status);
        assertThat(res.headers().firstValue("Content-Type")).hasValueSatisfying(
            ct -> assertThat(ct).startsWith("application/problem+json"));
        assertThat(res.body()).contains("\"code\":\"" + code + "\"");
    }

    @Test
    void firewallRejectedUrlGives400ProblemDetail() throws Exception {
        assertProblem(send("GET", "/api/v1/places//x"), 400, "VALIDATION_ERROR");
        assertProblem(send("GET", "/api/v1/places;jsessionid=x"), 400, "VALIDATION_ERROR");
    }

    @Test
    void tomcatLevelRejectionIsProblemDetailWithoutServerInfo() throws Exception {
        // Bị Tomcat chặn trước khi vào Spring (không qua /error).
        for (String path : new String[] {"/api/v1/places/a%2Fb", "/api/v1/places/%ZZ", "/api/v1/places?q=a|b"}) {
            RawResponse res = sendRaw(path);
            assertThat(res.status()).as(path + " → " + res.body()).isEqualTo(400);
            assertThat(res.header("Content-Type")).as(path).startsWith("application/problem+json")
                .containsIgnoringCase("charset=UTF-8");
            assertThat(res.header("X-Content-Type-Options")).as(path).isEqualTo("nosniff");
            assertThat(res.header("Cache-Control")).as(path).isEqualTo("no-store");
            assertThat(res.body()).as(path).contains("\"code\":\"VALIDATION_ERROR\"")
                .contains("Yêu cầu không hợp lệ") // khoá mã hoá UTF-8 của chữ có dấu
                .doesNotContain("Tomcat").doesNotContain("<html");
        }
    }

    @Test
    void nonUtf8QueryGives400() throws Exception {
        assertProblem(send("GET", "/api/v1/places?q=Ngu+H%e0nh"), 400, "VALIDATION_ERROR");
        assertProblem(send("GET", "/api/v1/places/autocomplete?q=%e0%e0"), 400, "VALIDATION_ERROR");
    }

    @Test
    void exceptionFromFilterGives500ProblemDetailNot401() throws Exception {
        HttpResponse<String> res = send("GET", BoomFilterConfig.PATH);
        assertProblem(res, 500, "INTERNAL_ERROR");
        assertThat(res.body()).doesNotContain("internal-secret-detail")
            // instance là đường dẫn gốc, không phải "/error".
            .contains("\"instance\":\"" + BoomFilterConfig.PATH + "\"");
    }

    @Test
    void errorEndpointIsNotDirectlyReachable() throws Exception {
        assertProblem(send("GET", "/error"), 401, "UNAUTHORIZED");
        // Endpoint bị denyAll vẫn bị chặn ở filter (không dò được qua 404).
        assertProblem(send("DELETE", "/api/v1/places"), 401, "UNAUTHORIZED");
        assertProblem(send("GET", "/api/v1/khong-ton-tai"), 401, "UNAUTHORIZED");
    }

    @Test
    void methodNotAllowedKeepsAllowHeaderAndVietnameseDetail() throws Exception {
        HttpResponse<String> res = send("POST", "/actuator/health");
        assertProblem(res, 405, "BAD_REQUEST");
        assertThat(res.headers().firstValue("Allow")).isPresent();
        assertThat(res.body()).contains("Phương thức HTTP không được hỗ trợ");
    }

    @Test
    void headIsAllowedOnPublicReadEndpoints() throws Exception {
        assertThat(send("HEAD", "/api/v1/places").statusCode()).isEqualTo(200);
        assertThat(send("HEAD", "/api/v1/areas").statusCode()).isEqualTo(200);
        // Từ trình duyệt (có Origin hợp lệ) cũng được, không bị CORS chặn 403.
        HttpRequest cors = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/places"))
            .header("Origin", "http://localhost:5173").method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
        assertThat(http.send(cors, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);
    }

    // ---------- giới hạn kích thước body (RequestSizeConfig) ----------

    private static String bigLoginJson() {
        return "{\"email\":\"a@example.com\",\"password\":\"" + "x".repeat(200_000) + "\"}";
    }

    @Test
    void jsonBodyOverLimitIsRejectedWith413BeforeParsing() throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/login"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(bigLoginJson())).build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isEqualTo(413);
        assertThat(res.body()).contains("\"code\":\"BAD_REQUEST\"").contains("quá lớn");
    }

    @Test
    void chunkedJsonBodyOverLimitStopsReading() throws Exception {
        // ofInputStream: không biết độ dài → gửi chunked, không có Content-Length; stream đếm byte phải tự dừng
        byte[] body = bigLoginJson().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/login"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new java.io.ByteArrayInputStream(body))).build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        // 413 (stream đếm byte), không phải lỗi validate mật khẩu quá dài
        assertThat(res.statusCode()).isEqualTo(413);
        assertThat(res.body()).contains("\"code\":\"BAD_REQUEST\"").contains("quá lớn");
    }

    @Test
    void nonJsonBodiesAreLimitedTooAnd413KeepsCorsHeaders() throws Exception {
        for (String type : new String[] {"application/x-www-form-urlencoded", "text/plain"}) {
            HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/login"))
                .header("Content-Type", type).header("Origin", "http://localhost:5173")
                .POST(HttpRequest.BodyPublishers.ofString("a=" + "x".repeat(200_000))).build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            assertThat(res.statusCode()).as(type).isEqualTo(413);
            // Filter chạy sau CorsFilter của Security: FE khác origin vẫn đọc được lỗi
            assertThat(res.headers().firstValue("Access-Control-Allow-Origin")).as(type).hasValue("http://localhost:5173");
        }
    }

    @Test
    void chunkedFormPostOverLimitIs413() throws Exception {
        // Form POST do Tomcat tự đọc (getParameterMap), không qua stream đếm byte: trần là max-http-form-post-size.
        // ofInputStream → chunked, không có Content-Length. Trước: 1 MB đọc hết rồi 415; 3 MB → 400 "mã hoá UTF-8".
        for (int size : new int[] {100_000, 3_000_000}) {
            byte[] body = ("a=" + "x".repeat(size)).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
            HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new java.io.ByteArrayInputStream(body))).build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            assertThat(res.statusCode()).as("size " + size).isEqualTo(413);
            assertThat(res.body()).as("size " + size).contains("quá lớn");
        }
    }

    /**
     * FormContentFilter (mặc định bật, chạy trước Security) đọc hết body form của PUT trước khi trả 401: khách chưa
     * đăng nhập làm server giữ thread và bộ nhớ. Đã tắt → server trả lời ngay khi chưa gửi xong body.
     */
    @Test
    void unauthenticatedFormPutIsAnsweredWithoutReadingBody() throws Exception {
        try (var socket = new java.net.Socket("localhost", port)) {
            socket.setSoTimeout(5000);
            var out = socket.getOutputStream();
            out.write(("PUT /api/v1/reviews/1 HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n"
                + "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: 50000\r\n\r\na=b")
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            out.flush();
            // Chỉ gửi 3/50000 byte: nếu server chờ đọc hết body thì hết 5 s → SocketTimeoutException
            String status = new String(socket.getInputStream().readNBytes(12), java.nio.charset.StandardCharsets.ISO_8859_1);
            assertThat(status).isEqualTo("HTTP/1.1 401");
        }
    }

    @Test
    void normalSizedJsonStillWorks() throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/login"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"nobody@example.com\",\"password\":\"wrong-pass-1\"}"))
            .build();
        assertThat(http.send(req, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
    }
}
