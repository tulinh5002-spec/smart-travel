package vn.smarttravel.weather.web;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;
import vn.smarttravel.place.seed.SeedService;
import vn.smarttravel.weather.service.WeatherService;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * /weather/* với một Open-Meteo giả (JDK HttpServer) để thử cả đường thành công lẫn lỗi (HTTP 500, JSON hỏng,
 * hết giờ). Context riêng (thuộc tính app.weather.base-url khác) nên có container Postgres riêng.
 * Clock cố định: 2026-11-16 06:00 giờ VN.
 */
@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
@AutoConfigureMockMvc
class WeatherControllerIT {

    static final HttpServer SERVER;
    static volatile int status = 200;
    static volatile String currentBody;
    static volatile String dailyBody;
    static volatile long delayMs = 0;
    /** > 0: gửi header ngay rồi rỉ body từng byte, mỗi byte cách nhau chừng này ms. */
    static volatile long dripMs = 0;
    static final List<String> requests = new CopyOnWriteArrayList<>();

    static {
        try {
            SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        SERVER.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        SERVER.createContext("/v1/forecast", ex -> {
            String q = ex.getRequestURI().getRawQuery();
            requests.add(q);
            try {
                if (delayMs > 0) Thread.sleep(delayMs);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] body = (q.contains("current=") ? currentBody : dailyBody).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, body.length);
            try (OutputStream os = ex.getResponseBody()) {
                if (dripMs > 0) {
                    for (byte b : body) {
                        os.write(b);
                        os.flush();
                        Thread.sleep(dripMs);
                    }
                } else {
                    os.write(body);
                }
            } catch (IOException ignored) {
                // client đã bỏ (hết giờ)
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        SERVER.start();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("app.weather.base-url", () -> "http://127.0.0.1:" + SERVER.getAddress().getPort());
    }

    @AfterAll
    static void stop() {
        SERVER.stop(0);
    }

    @Autowired MockMvc mvc;
    @Autowired WeatherService weather;
    @Autowired SeedService seed;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void reset() {
        seed.load();
        weather.invalidate();
        requests.clear();
        status = 200;
        delayMs = 0;
        dripMs = 0;
        currentBody = current(0, 20);
        dailyBody = daily(LocalDate.of(2026, 11, 16), 8, 20);
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM place").update();
        jdbc.sql("DELETE FROM area").update();
        jdbc.sql("DELETE FROM tag").update();
    }

    static String current(int code, Integer rainProb) {
        return """
            {"timezone":"Asia/Ho_Chi_Minh","current":{"time":"2026-11-16T05:45","interval":900,"temperature_2m":24.6,
             "apparent_temperature":27.1,"weather_code":%d,"relative_humidity_2m":84,"wind_speed_10m":14.2,
             "precipitation_probability":%s}}""".formatted(code, rainProb);
    }

    /** `n` ngày từ `from`; ngày đầu có xác suất mưa `firstRain`, các ngày sau 30%. */
    static String daily(LocalDate from, int n, int firstRain) {
        String dates = IntStream.range(0, n).mapToObj(i -> "\"" + from.plusDays(i) + "\"").collect(Collectors.joining(","));
        String codes = IntStream.range(0, n).mapToObj(i -> i % 2 == 0 ? "3" : "80").collect(Collectors.joining(","));
        String max = IntStream.range(0, n).mapToObj(i -> "27.5").collect(Collectors.joining(","));
        String min = IntStream.range(0, n).mapToObj(i -> "22.1").collect(Collectors.joining(","));
        String rain = IntStream.range(0, n).mapToObj(i -> i == 0 ? String.valueOf(firstRain) : "30").collect(Collectors.joining(","));
        return """
            {"daily":{"time":[%s],"weather_code":[%s],"temperature_2m_max":[%s],"temperature_2m_min":[%s],
             "precipitation_probability_max":[%s]}}""".formatted(dates, codes, max, min, rain);
    }

    // ---------- /forecast ----------

    @Test
    void forecastReturnsCurrentAndSevenDays() throws Exception {
        mvc.perform(get("/api/v1/weather/forecast"))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", containsString("max-age=300")))
            .andExpect(jsonPath("$.current.temp").value(24.6))
            .andExpect(jsonPath("$.current.feelsLike").value(27.1))
            .andExpect(jsonPath("$.current.code").value(0))
            .andExpect(jsonPath("$.current.rainProb").value(20))
            .andExpect(jsonPath("$.current.humidity").value(84))
            .andExpect(jsonPath("$.current.windKmh").value(14.2))
            .andExpect(jsonPath("$.current.updatedAt").value("2026-11-16T05:45:00+07:00"))
            .andExpect(jsonPath("$.days", hasSize(7)))
            .andExpect(jsonPath("$.days[0].date").value("2026-11-16"))
            .andExpect(jsonPath("$.days[0].tMin").value(22.1))
            .andExpect(jsonPath("$.days[0].tMax").value(27.5))
            .andExpect(jsonPath("$.days[1].code").value(80))
            .andExpect(jsonPath("$.days[6].date").value("2026-11-22"))
            .andExpect(jsonPath("$.bestTime").doesNotExist());

        assertThat(requests).hasSize(2);
        assertThat(requests).allSatisfy(q -> assertThat(q)
            .contains("latitude=16.0544", "longitude=108.2022", "timezone=Asia%2FHo_Chi_Minh"));
        assertThat(requests).anySatisfy(q -> assertThat(q).contains("forecast_days=8"));
    }

    @Test
    void forecastIsCachedAndDoesNotCallOpenMeteoAgain() throws Exception {
        mvc.perform(get("/api/v1/weather/forecast")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/weather/forecast")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/weather/suggestions")).andExpect(status().isOk());
        assertThat(requests).hasSize(2);
    }

    @Test
    void forecastDropsDaysBeforeToday() throws Exception {
        dailyBody = daily(LocalDate.of(2026, 11, 15), 8, 20); // cache từ hôm qua (cache daily chỉ 1h)
        mvc.perform(get("/api/v1/weather/forecast"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.days", hasSize(7)))
            .andExpect(jsonPath("$.days[0].date").value("2026-11-16"));
    }

    @Test
    void nullRainProbabilityIsAllowed() throws Exception {
        currentBody = current(2, null);
        mvc.perform(get("/api/v1/weather/forecast"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.current.rainProb").value(nullValue()));
    }

    @Test
    void openMeteoHttpErrorGives503AndIsNotRetriedImmediately() throws Exception {
        status = 500;
        currentBody = "{}";
        mvc.perform(get("/api/v1/weather/forecast"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("WEATHER_UNAVAILABLE"))
            // lỗi không được cache ở trình duyệt/proxy (Spring Security đặt no-store)
            .andExpect(header().string("Cache-Control", allOf(containsString("no-store"), not(containsString("max-age=300")))));
        int calls = requests.size();
        mvc.perform(get("/api/v1/weather/forecast")).andExpect(status().isServiceUnavailable());
        assertThat(requests).hasSize(calls);
    }

    @Test
    void malformedOrIncompleteResponsesGive503() throws Exception {
        for (String body : List.of("not json", "{\"current\":{}}", "[]",
            "{\"current\":{\"time\":\"x\",\"temperature_2m\":\"hot\"}}",
            current(0, 150), current(500, 20))) {
            weather.invalidate();
            currentBody = body;
            mvc.perform(get("/api/v1/weather/forecast"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("WEATHER_UNAVAILABLE"));
        }
        weather.invalidate();
        // mảng lệch độ dài
        dailyBody = daily(LocalDate.of(2026, 11, 16), 3, 20).replace("\"precipitation_probability_max\":[20,30,30]",
            "\"precipitation_probability_max\":[20]");
        mvc.perform(get("/api/v1/weather/forecast")).andExpect(status().isServiceUnavailable());
        // toàn ngày đã qua
        weather.invalidate();
        dailyBody = daily(LocalDate.of(2026, 10, 1), 3, 20);
        mvc.perform(get("/api/v1/weather/forecast")).andExpect(status().isServiceUnavailable());
    }

    @Test
    void slowOpenMeteoTimesOut() throws Exception {
        delayMs = 8000;
        long start = System.nanoTime();
        mvc.perform(get("/api/v1/weather/forecast")).andExpect(status().isServiceUnavailable());
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertThat(ms).isLessThan(7000);
    }

    @Test
    void slowBodyAfterHeadersTimesOutAndIsNotRetried() throws Exception {
        // header 200 tới ngay, body rỉ 1 byte/200 ms (~50 s): HttpRequest.timeout không cắt — phải là hạn của cả lần gọi
        dripMs = 200;
        long start = System.nanoTime();
        mvc.perform(get("/api/v1/weather/forecast"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("WEATHER_UNAVAILABLE"));
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(7000);
        mvc.perform(get("/api/v1/weather/suggestions")).andExpect(status().isServiceUnavailable());
        assertThat(requests).hasSize(1);
    }

    @Test
    void concurrentRequestsWhileOpenMeteoHangsCallItOnlyOnce() throws Exception {
        // Open-Meteo treo: request đầu hết giờ (5 s) và ghi nhận lỗi; các request đang chờ cùng khoá cache
        // không được tự gọi lại Open-Meteo lần lượt (trước khi sửa: 4 lần, request cuối chờ ~20 s).
        delayMs = 8000;
        int n = 4;
        var pool = java.util.concurrent.Executors.newFixedThreadPool(n);
        try {
            long start = System.nanoTime();
            List<java.util.concurrent.Future<Integer>> results = IntStream.range(0, n)
                .mapToObj(i -> pool.submit(() -> mvc.perform(get(i % 2 == 0 ? "/api/v1/weather/forecast" : "/api/v1/weather/suggestions"))
                    .andReturn().getResponse().getStatus()))
                .toList();
            for (int i = 0; i < n; i++) assertThat(results.get(i).get()).isEqualTo(503);
            long ms = (System.nanoTime() - start) / 1_000_000;
            assertThat(requests).hasSize(1);
            assertThat(ms).isLessThan(8000);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void outOfRangeNumbersFromOpenMeteoAre503NotInternalError() throws Exception {
        // 1e10 qua được kiểm tra "số nguyên" nhưng asInt() của Jackson 3 ném JsonNodeException
        currentBody = current(0, 20).replace("\"weather_code\":0", "\"weather_code\":1e10");
        mvc.perform(get("/api/v1/weather/forecast"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("WEATHER_UNAVAILABLE"));
        mvc.perform(get("/api/v1/weather/suggestions"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("WEATHER_UNAVAILABLE"));
        // lỗi đã được ghi nhận: lần sau không gọi lại Open-Meteo
        assertThat(requests).hasSize(1);

        weather.invalidate();
        requests.clear();
        dailyBody = daily(LocalDate.of(2026, 11, 16), 8, 20).replace("\"weather_code\":[3,", "\"weather_code\":[1e300,");
        currentBody = current(0, 20);
        mvc.perform(get("/api/v1/weather/forecast"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("WEATHER_UNAVAILABLE"));
    }

    // ---------- /suggestions ----------

    @Test
    void sunnyTodaySuggestsOutdoorPlaces() throws Exception {
        currentBody = current(1, 10);
        dailyBody = daily(LocalDate.of(2026, 11, 16), 8, 10);
        mvc.perform(get("/api/v1/weather/suggestions"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rainy").value(false))
            .andExpect(jsonPath("$.places", hasSize(3)))
            .andExpect(jsonPath("$.places[*].indoor", everyItem(is(false))))
            .andExpect(jsonPath("$.places[*].category", everyItem(not("HOTEL"))));
    }

    @Test
    void rainyTodaySuggestsIndoorPlaces() throws Exception {
        // trời đang quang nhưng xác suất mưa trong ngày cao
        currentBody = current(1, 10);
        dailyBody = daily(LocalDate.of(2026, 11, 16), 8, 80);
        mvc.perform(get("/api/v1/weather/suggestions"))
            .andExpect(jsonPath("$.rainy").value(true))
            .andExpect(jsonPath("$.places", hasSize(3)))
            .andExpect(jsonPath("$.places[*].indoor", everyItem(is(true))))
            .andExpect(jsonPath("$.places[*].category", everyItem(not("HOTEL"))));

        // đang mưa rào dù xác suất trong ngày thấp
        weather.invalidate();
        currentBody = current(81, 10);
        dailyBody = daily(LocalDate.of(2026, 11, 16), 8, 10);
        mvc.perform(get("/api/v1/weather/suggestions"))
            .andExpect(jsonPath("$.rainy").value(true))
            .andExpect(jsonPath("$.places[*].indoor", everyItem(is(true))));
    }

    @Test
    void openMeteoDownGives503ForSuggestions() throws Exception {
        status = 503;
        mvc.perform(get("/api/v1/weather/suggestions"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("WEATHER_UNAVAILABLE"));
    }

    @Test
    void suggestionsAreSortedByRatingAndPublishedOnly() throws Exception {
        currentBody = current(1, 10);
        dailyBody = daily(LocalDate.of(2026, 11, 16), 8, 10);
        jdbc.sql("UPDATE place SET avg_rating = 4.9, review_count = 5 WHERE slug = 'deo-hai-van'").update();
        jdbc.sql("UPDATE place SET avg_rating = 4.8, review_count = 5, status = 'DRAFT' WHERE slug = 'ba-na-hills'").update();
        mvc.perform(get("/api/v1/weather/suggestions"))
            .andExpect(jsonPath("$.places[0].slug").value("deo-hai-van"))
            .andExpect(jsonPath("$.places[*].slug", not(hasItem("ba-na-hills"))));
    }
}
