package vn.smarttravel.place.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Duration;

/** Số liệu công khai cho trang chủ (docs/API.md GET /stats/public); chỉ đếm dữ liệu PUBLISHED. */
@Service
public class StatsService {

    static final Duration TTL = Duration.ofMinutes(10);

    /** foodPlaces = FOOD + CAFE; categories = số loại hình đang có địa điểm; tags = số tag đang được gắn. */
    public record PublicStats(long places, long foodPlaces, long categories, long tags) {}

    private final JdbcClient jdbc;
    private final Cache<Boolean, PublicStats> cache = Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(1).build();

    public StatsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public PublicStats publicStats() {
        return cache.get(Boolean.TRUE, k -> load());
    }

    /** Bỏ số liệu đã cache (dữ liệu địa điểm vừa đổi: seed, form admin, test). */
    public void invalidate() {
        cache.invalidateAll();
    }

    private PublicStats load() {
        return jdbc.sql("""
                SELECT count(*)                                              AS places,
                       count(*) FILTER (WHERE p.category IN ('FOOD', 'CAFE')) AS food_places,
                       count(DISTINCT p.category)                            AS categories,
                       (SELECT count(DISTINCT pt.tag_id) FROM place_tag pt
                          JOIN place q ON q.id = pt.place_id WHERE q.status = 'PUBLISHED') AS tags
                FROM place p WHERE p.status = 'PUBLISHED'""")
            .query((rs, i) -> new PublicStats(rs.getLong("places"), rs.getLong("food_places"),
                rs.getLong("categories"), rs.getLong("tags")))
            .single();
    }
}
