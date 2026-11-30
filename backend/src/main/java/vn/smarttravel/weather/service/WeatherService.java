package vn.smarttravel.weather.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import vn.smarttravel.common.error.ApiException;
import vn.smarttravel.place.dto.PlaceDtos.PlaceCard;
import vn.smarttravel.place.service.PlaceService;
import vn.smarttravel.weather.client.OpenMeteoClient;
import vn.smarttravel.weather.client.WeatherUnavailableException;
import vn.smarttravel.weather.dto.WeatherDtos.CurrentWeather;
import vn.smarttravel.weather.dto.WeatherDtos.DayForecast;
import vn.smarttravel.weather.dto.WeatherDtos.Forecast;
import vn.smarttravel.weather.dto.WeatherDtos.Suggestions;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

/**
 * Thời tiết cho /weather (docs/API.md, PARAMS.md). Open-Meteo lỗi thì /forecast và /suggestions trả 503
 * `WEATHER_UNAVAILABLE`; phần còn lại của web không phụ thuộc Open-Meteo.
 */
@Service
public class WeatherService {

    private static final Logger log = LoggerFactory.getLogger(WeatherService.class);

    static final Duration CURRENT_TTL = Duration.ofMinutes(15);
    static final Duration DAILY_TTL = Duration.ofHours(1);
    /** Sau một lần lỗi, không gọi lại Open-Meteo trong khoảng này (tránh mỗi request chờ hết giờ 5 s). */
    static final Duration FAILURE_TTL = Duration.ofMinutes(1);
    /** Lấy dư 1 ngày để sau nửa đêm (cache còn ngày hôm qua) vẫn đủ FORECAST_DAYS ngày. */
    static final int FETCH_DAYS = 8;
    static final int FORECAST_DAYS = 7;
    /** Hôm nay được coi là mưa khi xác suất mưa trong ngày ≥ ngưỡng này hoặc trời đang mưa. */
    public static final int RAIN_PROB_THRESHOLD = 60;
    static final int SUGGESTION_COUNT = 3;

    private final OpenMeteoClient client;
    private final PlaceService places;
    private final Clock clock;

    private final Cache<Boolean, CurrentWeather> current = Caffeine.newBuilder().expireAfterWrite(CURRENT_TTL).maximumSize(1).build();
    private final Cache<Boolean, List<DayForecast>> daily = Caffeine.newBuilder().expireAfterWrite(DAILY_TTL).maximumSize(1).build();
    private final Cache<Boolean, Boolean> recentFailure = Caffeine.newBuilder().expireAfterWrite(FAILURE_TTL).maximumSize(1).build();

    public WeatherService(OpenMeteoClient client, PlaceService places, Clock clock) {
        this.client = client;
        this.places = places;
        this.clock = clock;
    }

    public Forecast forecast() {
        CurrentWeather now = fetch(current, client::current);
        List<DayForecast> days = upcomingDays();
        return new Forecast(now, days.subList(0, Math.min(FORECAST_DAYS, days.size())));
    }

    /**
     * 3 địa điểm (không gồm khách sạn) hợp thời tiết hôm nay, rating cao trước: mưa → chỉ điểm trong nhà,
     * không mưa → điểm ngoài trời. Open-Meteo lỗi → 503.
     */
    public Suggestions suggestions() {
        CurrentWeather now = fetch(current, client::current);
        DayForecast today = upcomingDays().getFirst();
        boolean rainy = isRainCode(now.code()) || (today.rainProb() != null && today.rainProb() >= RAIN_PROB_THRESHOLD);
        return new Suggestions(rainy, picks(rainy));
    }

    private List<PlaceCard> picks(boolean indoor) {
        return places.list(new PlaceService.ListParams(null, null, null, null, null, null, indoor, null,
                "rating", 0, 12)).items().stream()
            .filter(p -> !"HOTEL".equals(p.category()))
            .limit(SUGGESTION_COUNT)
            .toList();
    }

    /** Bỏ dữ liệu đã cache và trạng thái lỗi gần đây (test). */
    public void invalidate() {
        current.invalidateAll();
        daily.invalidateAll();
        recentFailure.invalidateAll();
    }

    /** Dự báo từ hôm nay; dữ liệu cache từ hôm qua (qua nửa đêm) thì bỏ các ngày đã qua. */
    private List<DayForecast> upcomingDays() {
        LocalDate today = today();
        List<DayForecast> days = fetch(daily, () -> client.daily(FETCH_DAYS)).stream()
            .filter(d -> !d.date().isBefore(today)).toList();
        if (days.isEmpty()) {
            daily.invalidateAll();
            throw unavailable();
        }
        return days;
    }

    private <T> T fetch(Cache<Boolean, T> cache, java.util.function.Supplier<T> loader) {
        T hit = cache.getIfPresent(Boolean.TRUE);
        if (hit != null) return hit;
        if (recentFailure.getIfPresent(Boolean.TRUE) != null) throw unavailable();
        try {
            return cache.get(Boolean.TRUE, k -> {
                // Caffeine không lưu kết quả lỗi: các luồng đang chờ cùng khoá sẽ tự chạy lại loader lần lượt.
                // Kiểm tra lại ở đây để chúng trả 503 ngay thay vì mỗi luồng gọi Open-Meteo thêm một lần.
                if (recentFailure.getIfPresent(Boolean.TRUE) != null) throw new WeatherUnavailableException("Vừa lỗi");
                try {
                    return loader.get();
                } catch (RuntimeException e) {
                    // Ghi nhận lỗi TRƯỚC khi Caffeine nhả khoá (ghi sau cache.get thì luồng chờ kịp gọi lại — đã tái hiện)
                    recentFailure.put(Boolean.TRUE, Boolean.TRUE);
                    log.warn("Open-Meteo lỗi: {}", e.toString());
                    throw e;
                }
            });
        } catch (RuntimeException e) { // mọi lỗi khi nạp (kể cả lỗi lạ từ Jackson) đều coi là Open-Meteo không dùng được
            recentFailure.put(Boolean.TRUE, Boolean.TRUE);
            throw unavailable();
        }
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    /** Mã WMO có mưa: mưa phùn 51–57, mưa 61–67, mưa rào 80–82, dông 95–99. */
    static boolean isRainCode(int code) {
        return (code >= 51 && code <= 67) || (code >= 80 && code <= 82) || code >= 95;
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "WEATHER_UNAVAILABLE",
            "Chưa lấy được dự báo thời tiết, vui lòng thử lại sau");
    }
}
