package vn.smarttravel.weather.dto;

import vn.smarttravel.place.dto.PlaceDtos.PlaceCard;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** DTO của /weather/* (docs/API.md). Nhiệt độ °C, gió km/h, xác suất mưa %. `code` là mã WMO của Open-Meteo. */
public final class WeatherDtos {

    private WeatherDtos() {}

    /** `rainProb` có thể null (Open-Meteo không phải lúc nào cũng có xác suất mưa cho giờ hiện tại). */
    public record CurrentWeather(double temp, double feelsLike, int code, Integer rainProb, int humidity,
                                 double windKmh, OffsetDateTime updatedAt) {}

    public record DayForecast(LocalDate date, int code, double tMin, double tMax, Integer rainProb) {}

    public record Forecast(CurrentWeather current, List<DayForecast> days) {}

    /** `rainy`: hôm nay mưa (đang mưa hoặc xác suất mưa trong ngày ≥ ngưỡng) → `places` là điểm trong nhà. */
    public record Suggestions(boolean rainy, List<PlaceCard> places) {}
}
