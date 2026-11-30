package vn.smarttravel.weather.web;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.smarttravel.weather.dto.WeatherDtos.Forecast;
import vn.smarttravel.weather.dto.WeatherDtos.Suggestions;
import vn.smarttravel.weather.service.WeatherService;

import java.time.Duration;

@RestController
@RequestMapping("/api/v1/weather")
public class WeatherController {

    private final WeatherService weather;

    public WeatherController(WeatherService weather) {
        this.weather = weather;
    }

    @GetMapping("/forecast")
    public ResponseEntity<Forecast> forecast() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
            .body(weather.forecast());
    }

    /** Không cache ở trình duyệt: trường favorite/wishlisted của PlaceCard phụ thuộc người dùng (D18). */
    @GetMapping("/suggestions")
    public Suggestions suggestions() {
        return weather.suggestions();
    }
}
