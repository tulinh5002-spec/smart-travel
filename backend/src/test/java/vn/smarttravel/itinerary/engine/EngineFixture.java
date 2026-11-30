package vn.smarttravel.itinerary.engine;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import vn.smarttravel.itinerary.engine.EngineTypes.Category;
import vn.smarttravel.itinerary.engine.EngineTypes.LodgingMode;
import vn.smarttravel.itinerary.engine.EngineTypes.Pace;
import vn.smarttravel.itinerary.engine.EngineTypes.SpendLevel;
import vn.smarttravel.itinerary.engine.EngineTypes.Transport;
import vn.smarttravel.itinerary.engine.EngineTypes.Zone;
import vn.smarttravel.itinerary.engine.PlaceSnapshot.Hours;
import vn.smarttravel.itinerary.engine.PlaceSnapshot.Price;

/** Dữ liệu giả cho test engine: {@code engine/places.json} (26 địa điểm, giá/giờ tự đặt, không phải dữ liệu thật). */
final class EngineFixture {

    /** Thứ Hai. */
    static final LocalDate MONDAY = LocalDate.of(2026, 11, 23);
    static final LocalDate TUESDAY = MONDAY.plusDays(1);

    private EngineFixture() {
    }

    record HoursJson(List<Integer> days, String open, String close) {
    }

    record PlaceJson(long id, String slug, Category category, Zone zone, double lat, double lng,
                     int avgVisitMinutes, int priceLevel, double avgRating, int reviewCount, boolean indoor,
                     Set<String> tags, List<Price> prices, HoursJson hours) {
    }

    static List<PlaceSnapshot> places() {
        try (InputStream in = EngineFixture.class.getResourceAsStream("/engine/places.json")) {
            List<PlaceJson> raw = JsonMapper.builder().build().readValue(in, new TypeReference<List<PlaceJson>>() {
            });
            return raw.stream().map(EngineFixture::toSnapshot).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static PlaceSnapshot toSnapshot(PlaceJson p) {
        List<Hours> hours = new ArrayList<>();
        if (p.hours() != null) {
            for (int dow : p.hours().days()) {
                hours.add(new Hours(dow, LocalTime.parse(p.hours().open()), LocalTime.parse(p.hours().close())));
            }
        }
        return new PlaceSnapshot(p.id(), p.slug(), p.slug(), p.category(), p.zone(), p.lat(), p.lng(),
                p.avgVisitMinutes(), p.priceLevel(), p.avgRating(), p.reviewCount(), p.indoor(),
                p.tags(), p.prices(), hours);
    }

    /** Yêu cầu mặc định: 3 ngày, 2 người lớn, 10 triệu, Tiêu chuẩn, Vừa, xe máy, khách sạn tự chọn. */
    static Builder request() {
        return new Builder();
    }

    static final class Builder {
        LocalDate startDate = TUESDAY;
        int days = 3;
        int adults = 2;
        int children = 0;
        long budget = 10_000_000L;
        SpendLevel spend = SpendLevel.STANDARD;
        List<String> interests = List.of("lich-su", "thien-nhien");
        Pace pace = Pace.NORMAL;
        Transport transport = Transport.MOTORBIKE;
        LodgingMode lodging = LodgingMode.AUTO;
        Long lodgingPlaceId;
        List<Long> must = List.of();
        List<Long> exclude = List.of();

        Builder start(LocalDate d) { startDate = d; return this; }
        Builder days(int d) { days = d; return this; }
        Builder adults(int a) { adults = a; return this; }
        Builder children(int c) { children = c; return this; }
        Builder budget(long b) { budget = b; return this; }
        Builder spend(SpendLevel s) { spend = s; return this; }
        Builder interests(String... t) { interests = List.of(t); return this; }
        Builder pace(Pace p) { pace = p; return this; }
        Builder transport(Transport t) { transport = t; return this; }
        Builder lodging(LodgingMode m, Long id) { lodging = m; lodgingPlaceId = id; return this; }
        Builder must(Long... ids) { must = List.of(ids); return this; }
        Builder exclude(Long... ids) { exclude = List.of(ids); return this; }

        TripInput build() {
            return new TripInput(startDate, days, adults, children, budget, spend, interests, pace, transport,
                    lodging, lodgingPlaceId, must, exclude);
        }
    }
}
