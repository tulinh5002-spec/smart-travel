package vn.smarttravel.weather.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import vn.smarttravel.common.config.ClockConfig;
import vn.smarttravel.weather.dto.WeatherDtos.CurrentWeather;
import vn.smarttravel.weather.dto.WeatherDtos.DayForecast;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Gọi Open-Meteo (không cần khoá) cho toạ độ Đà Nẵng (docs/TECH.md 7.4). Mọi lỗi (mạng, hết giờ, HTTP ≠ 200,
 * JSON thiếu/sai kiểu) đều thành {@link WeatherUnavailableException} để tầng trên chỉ phải xử lý một trường hợp.
 */
@Component
public class OpenMeteoClient {

    static final double LAT = 16.0544;
    static final double LNG = 108.2022;
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    /**
     * Hạn cho CẢ lần gọi (kết nối + header + body). `HttpRequest.timeout` chỉ tính tới khi nhận xong header:
     * server gửi header rồi rỉ body chậm sẽ giữ request mãi (đã tái hiện: 12,6 s) nên phải chặn thêm ở `get()`.
     */
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);
    /** Trần kích thước phản hồi: phản hồi thật (8 ngày) chỉ khoảng 1 KB. */
    static final int MAX_BODY_BYTES = 256 * 1024;

    private final String baseUrl;
    private final ObjectMapper json;
    private final HttpClient http;

    public OpenMeteoClient(@Value("${app.weather.base-url:https://api.open-meteo.com}") String baseUrl, ObjectMapper json) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    public CurrentWeather current() {
        JsonNode c = field(get("current=temperature_2m,apparent_temperature,weather_code,relative_humidity_2m,"
            + "wind_speed_10m,precipitation_probability"), "current");
        return new CurrentWeather(numField(c, "temperature_2m"), numField(c, "apparent_temperature"), code(c, "weather_code"),
            percentOrNull(c, "precipitation_probability"), (int) Math.round(percent(c, "relative_humidity_2m")),
            numField(c, "wind_speed_10m"), localTime(c));
    }

    /** `days` ngày kể từ hôm nay (giờ Việt Nam), phần tử đầu là hôm nay. */
    public List<DayForecast> daily(int days) {
        JsonNode d = field(get("daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
            + "&forecast_days=" + days), "daily");
        JsonNode time = array(d, "time");
        int n = time.size();
        JsonNode codes = array(d, "weather_code", n), max = array(d, "temperature_2m_max", n),
            min = array(d, "temperature_2m_min", n), rain = array(d, "precipitation_probability_max", n);
        if (n == 0) throw new WeatherUnavailableException("Open-Meteo trả danh sách ngày rỗng");
        List<DayForecast> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            LocalDate date;
            try {
                date = LocalDate.parse(time.get(i).asString());
            } catch (RuntimeException e) {
                throw new WeatherUnavailableException("Ngày không hợp lệ: " + time.get(i));
            }
            out.add(new DayForecast(date, code(codes.get(i)), num(min.get(i), "temperature_2m_min"),
                num(max.get(i), "temperature_2m_max"), percentOrNull(rain.get(i))));
        }
        return out;
    }

    private JsonNode get(String query) {
        URI uri = URI.create(baseUrl + "/v1/forecast?latitude=" + LAT + "&longitude=" + LNG + "&" + query
            + "&timezone=" + ClockConfig.ZONE.getId().replace("/", "%2F"));
        HttpRequest req = HttpRequest.newBuilder(uri).timeout(REQUEST_TIMEOUT).header("Accept", "application/json").GET().build();
        CompletableFuture<HttpResponse<byte[]>> call = http.sendAsync(req, HttpResponse.BodyHandlers.ofByteArray());
        try {
            HttpResponse<byte[]> res = call.get(REQUEST_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            if (res.statusCode() != 200) throw new WeatherUnavailableException("Open-Meteo HTTP " + res.statusCode());
            if (res.body().length > MAX_BODY_BYTES) throw new WeatherUnavailableException("Phản hồi Open-Meteo quá lớn");
            return json.readTree(res.body());
        } catch (TimeoutException e) {
            call.cancel(true); // huỷ trao đổi HTTP, đóng kết nối
            throw new WeatherUnavailableException("Open-Meteo quá " + REQUEST_TIMEOUT.toSeconds() + " s");
        } catch (ExecutionException e) {
            throw new WeatherUnavailableException("Không gọi được Open-Meteo: " + e.getCause());
        } catch (InterruptedException e) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            throw new WeatherUnavailableException("Bị ngắt khi gọi Open-Meteo");
        } catch (WeatherUnavailableException e) {
            throw e;
        } catch (RuntimeException e) { // JSON hỏng (JacksonException là RuntimeException ở Jackson 3)
            throw new WeatherUnavailableException("Phản hồi Open-Meteo không đọc được: " + e.getMessage());
        }
    }

    private static JsonNode field(JsonNode root, String name) {
        JsonNode n = root == null ? null : root.get(name);
        if (n == null || !n.isObject()) throw new WeatherUnavailableException("Thiếu '" + name + "'");
        return n;
    }

    private static JsonNode array(JsonNode parent, String name) {
        JsonNode n = parent.get(name);
        if (n == null || !n.isArray()) throw new WeatherUnavailableException("Thiếu mảng '" + name + "'");
        return n;
    }

    private static JsonNode array(JsonNode parent, String name, int size) {
        JsonNode n = array(parent, name);
        if (n.size() != size) throw new WeatherUnavailableException("Mảng '" + name + "' lệch độ dài");
        return n;
    }

    private static double numField(JsonNode parent, String name) {
        return num(parent.get(name), name);
    }

    private static double num(JsonNode n, String name) {
        if (n == null || !n.isNumber() || !Double.isFinite(n.asDouble()))
            throw new WeatherUnavailableException("'" + name + "' không phải số");
        return n.asDouble();
    }

    private static int code(JsonNode parent, String name) {
        return code(parent.get(name));
    }

    /** Mã WMO 0–99. */
    private static int code(JsonNode n) {
        // Kiểm tra trên double trước: asInt() của Jackson 3 ném JsonNodeException với số ngoài khoảng int (1e10)
        double v = n == null || !n.isNumber() ? Double.NaN : n.asDouble();
        if (!(v >= 0 && v <= 99) || v != Math.rint(v))
            throw new WeatherUnavailableException("Mã thời tiết không hợp lệ: " + n);
        return (int) v;
    }

    private static double percent(JsonNode parent, String name) {
        double v = numField(parent, name);
        if (v < 0 || v > 100) throw new WeatherUnavailableException("'" + name + "' ngoài 0–100");
        return v;
    }

    private static Integer percentOrNull(JsonNode parent, String name) {
        return percentOrNull(parent.get(name));
    }

    private static Integer percentOrNull(JsonNode n) {
        if (n == null || n.isNull()) return null;
        double v = num(n, "precipitation_probability");
        if (v < 0 || v > 100) throw new WeatherUnavailableException("Xác suất mưa ngoài 0–100");
        return (int) Math.round(v);
    }

    private static java.time.OffsetDateTime localTime(JsonNode c) {
        JsonNode t = c.get("time");
        try {
            LocalDateTime local = LocalDateTime.parse(t.asString());
            return local.atZone(ClockConfig.ZONE).toOffsetDateTime();
        } catch (RuntimeException e) {
            throw new WeatherUnavailableException("Thời điểm 'current.time' không hợp lệ");
        }
    }
}
