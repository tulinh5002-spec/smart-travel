package vn.smarttravel.itinerary.repo;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.smarttravel.itinerary.engine.EngineTypes.Category;
import vn.smarttravel.itinerary.engine.EngineTypes.PriceType;
import vn.smarttravel.itinerary.engine.EngineTypes.Zone;
import vn.smarttravel.itinerary.engine.PlaceSnapshot;
import vn.smarttravel.itinerary.engine.PlaceSnapshot.Hours;
import vn.smarttravel.itinerary.engine.PlaceSnapshot.Price;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Nạp ảnh chụp mọi địa điểm PUBLISHED cho engine (3 truy vấn: địa điểm + tag, giá, giờ mở cửa). */
@Repository
public class PlaceSnapshotRepository {

    private final JdbcClient jdbc;

    public PlaceSnapshotRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private record Row(long id, String slug, String name, Category category, Zone zone, double lat, double lng,
                       int avgVisitMinutes, int priceLevel, double avgRating, int reviewCount, boolean indoor,
                       Set<String> tags) {}

    public List<PlaceSnapshot> findAllPublished() {
        List<Row> rows = jdbc.sql("""
                SELECT p.id, p.slug, p.name, p.category, a.zone, p.lat, p.lng, p.avg_visit_minutes, p.price_level,
                       p.avg_rating, p.review_count, p.indoor,
                       ARRAY(SELECT t.slug FROM place_tag pt JOIN tag t ON t.id = pt.tag_id
                             WHERE pt.place_id = p.id ORDER BY t.slug) AS tags
                FROM place p JOIN area a ON a.id = p.area_id
                WHERE p.status = 'PUBLISHED'
                ORDER BY p.id""")
            .query((rs, i) -> new Row(rs.getLong("id"), rs.getString("slug"), rs.getString("name"),
                Category.valueOf(rs.getString("category")), Zone.valueOf(rs.getString("zone")),
                rs.getDouble("lat"), rs.getDouble("lng"), rs.getInt("avg_visit_minutes"), rs.getInt("price_level"),
                rs.getDouble("avg_rating"), rs.getInt("review_count"), rs.getBoolean("indoor"), tags(rs)))
            .list();

        Map<Long, List<Price>> prices = new HashMap<>();
        jdbc.sql("""
                SELECT pp.place_id, pp.price_type, pp.min_vnd, pp.max_vnd
                FROM place_price pp JOIN place p ON p.id = pp.place_id
                WHERE p.status = 'PUBLISHED'
                ORDER BY pp.place_id, pp.id""")
            .query(rs -> {
                prices.computeIfAbsent(rs.getLong("place_id"), k -> new ArrayList<>()).add(new Price(
                    PriceType.valueOf(rs.getString("price_type")), rs.getLong("min_vnd"), rs.getLong("max_vnd")));
            });

        Map<Long, List<Hours>> hours = new HashMap<>();
        jdbc.sql("""
                SELECT oh.place_id, oh.dow, oh.open_time, oh.close_time
                FROM opening_hours oh JOIN place p ON p.id = oh.place_id
                WHERE p.status = 'PUBLISHED'
                ORDER BY oh.place_id, oh.dow""")
            .query(rs -> {
                hours.computeIfAbsent(rs.getLong("place_id"), k -> new ArrayList<>()).add(new Hours(
                    rs.getInt("dow"), rs.getObject("open_time", LocalTime.class),
                    rs.getObject("close_time", LocalTime.class)));
            });

        return rows.stream().map(r -> new PlaceSnapshot(r.id(), r.slug(), r.name(), r.category(), r.zone(), r.lat(),
                r.lng(), r.avgVisitMinutes(), r.priceLevel(), r.avgRating(), r.reviewCount(), r.indoor(), r.tags(),
                prices.getOrDefault(r.id(), List.of()), hours.getOrDefault(r.id(), List.of())))
            .toList();
    }

    private static Set<String> tags(ResultSet rs) throws SQLException {
        Array arr = rs.getArray("tags");
        try {
            return Set.of((String[]) arr.getArray());
        } finally {
            arr.free();
        }
    }
}
