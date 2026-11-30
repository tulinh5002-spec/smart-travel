package vn.smarttravel.itinerary.engine;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;

import vn.smarttravel.itinerary.engine.EngineTypes.Category;
import vn.smarttravel.itinerary.engine.EngineTypes.PriceType;
import vn.smarttravel.itinerary.engine.EngineTypes.Zone;

/**
 * Ảnh chụp bất biến của một địa điểm PUBLISHED, đủ cho engine tính toán.
 * Nơi nạp snapshot (D10) chỉ đưa vào địa điểm PUBLISHED.
 *
 * @param hours giờ mở cửa theo thứ (1 = Thứ Hai … 7 = Chủ nhật); thiếu thứ = đóng cửa ngày đó.
 *              Danh sách rỗng = chưa có dữ liệu giờ (vd khách sạn) → engine coi là luôn mở.
 */
public record PlaceSnapshot(
        long id,
        String slug,
        String name,
        Category category,
        Zone zone,
        double lat,
        double lng,
        int avgVisitMinutes,
        int priceLevel,
        double avgRating,
        int reviewCount,
        boolean indoor,
        Set<String> tags,
        List<Price> prices,
        List<Hours> hours) {

    public PlaceSnapshot {
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(zone, "zone");
        tags = tags == null ? Set.of() : Set.copyOf(tags);
        prices = prices == null ? List.of() : List.copyOf(prices);
        hours = hours == null ? List.of() : List.copyOf(hours);
    }

    public record Price(PriceType type, long minVnd, long maxVnd) {
    }

    public record Hours(int dow, LocalTime open, LocalTime close) {
    }

    /** Giá cao nhất (theo {@code maxVnd}) của loại giá đã cho; PARAMS: giá có khoảng thì ước tính dùng max. */
    public OptionalLong maxPrice(PriceType type) {
        return prices.stream().filter(p -> p.type() == type).mapToLong(Price::maxVnd).max();
    }

    /** Có mở cửa vào thứ này không. Không có dữ liệu giờ thì coi là luôn mở. */
    public boolean isOpenOn(DayOfWeek day) {
        return hours.isEmpty() || hours.stream().anyMatch(h -> h.dow() == day.getValue());
    }
}
