package vn.smarttravel.weather.client;

/** Open-Meteo không dùng được (mạng, hết giờ, HTTP lỗi, dữ liệu sai). */
public class WeatherUnavailableException extends RuntimeException {

    public WeatherUnavailableException(String message) {
        super(message, null, false, false);
    }
}
