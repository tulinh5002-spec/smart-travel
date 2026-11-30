package vn.smarttravel.place.repo;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.smarttravel.place.dto.OpeningHoursDto;
import vn.smarttravel.place.dto.PlaceDtos.AreaRef;
import vn.smarttravel.place.dto.PlaceDtos.AutocompleteItem;
import vn.smarttravel.place.dto.PlaceDtos.PlaceCard;
import vn.smarttravel.place.dto.PlaceDtos.PriceDto;
import vn.smarttravel.place.dto.PlaceQuery;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Truy vấn đọc địa điểm (chỉ status PUBLISHED). Mọi giá trị người dùng đi qua tham số có tên. */
@Repository
public class PlaceRepository {

    /** Ngưỡng word_similarity (docs/TECH.md 6.3). */
    static final double TRGM_THRESHOLD = 0.35;

    // "Giá từ": giá chính (vé người lớn / mỗi người / mỗi đêm); không có thì lấy giá thấp nhất bất kỳ.
    private static final String PRICE_FROM = """
        COALESCE(
          (SELECT min(pp.min_vnd) FROM place_price pp WHERE pp.place_id = p.id
             AND pp.price_type IN ('TICKET_ADULT', 'MEAL_PER_PERSON', 'ROOM_PER_NIGHT')),
          (SELECT min(pp.min_vnd) FROM place_price pp WHERE pp.place_id = p.id))""";

    private static final String CARD_COLUMNS = """
        p.id, p.slug, p.name, p.category, p.area_id, a.slug AS area_slug, a.name AS area_name, p.image_url,
        p.avg_rating, p.review_count, p.avg_visit_minutes, p.lat, p.lng, p.indoor, %s AS price_from,
        ARRAY(SELECT t.slug FROM place_tag pt JOIN tag t ON t.id = pt.tag_id
              WHERE pt.place_id = p.id ORDER BY t.slug) AS tags""".formatted(PRICE_FROM);

    private static final String FROM_PUBLISHED = " FROM place p JOIN area a ON a.id = p.area_id WHERE p.status = 'PUBLISHED'";

    private static final String TSQUERY = "websearch_to_tsquery('simple', f_unaccent(:q))";
    private static final String TRGM = "word_similarity(f_unaccent(:q), f_unaccent(p.name))";
    /** Tương đương `TRGM >= TRGM_THRESHOLD` nhưng dùng được index GIN `idx_place_name_trgm`; cần {@link #useTrgmThreshold()}. */
    private static final String TRGM_MATCH = "f_unaccent(:q) <% f_unaccent(p.name)";

    private static final String DISTANCE_KM = """
        6371 * 2 * asin(sqrt(power(sin(radians(p.lat - :lat) / 2), 2)
          + cos(radians(:lat)) * cos(radians(p.lat)) * power(sin(radians(p.lng - :lng) / 2), 2)))""";

    private final JdbcClient jdbc;

    public PlaceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Dòng địa điểm kèm vài cột nội bộ cần cho bước sau (area_id, toạ độ). */
    public record CardRow(PlaceCard card, long areaId, double lat, double lng) {}

    /** `images` là ảnh phụ (chưa gồm ảnh đại diện). */
    public record DetailRow(CardRow base, String address, String description,
                            List<String> images, List<String> highlights, List<String> tips) {}

    // ---------- danh sách / tìm kiếm ----------

    public record PageRows(List<PlaceCard> items, long total) {}

    public PageRows search(PlaceQuery query) {
        Map<String, Object> params = new HashMap<>();
        StringBuilder where = new StringBuilder();
        String score = "0";
        if (query.q() != null) {
            useTrgmThreshold();
            params.put("q", query.q());
            where.append(" AND (p.search_tsv @@ ").append(TSQUERY).append(" OR ").append(TRGM_MATCH).append(")");
            score = "ts_rank(p.search_tsv, " + TSQUERY + ") * 2 + " + TRGM + " + 0.1 * p.avg_rating / 5";
        }
        if (query.category() != null) {
            where.append(" AND p.category = :category");
            params.put("category", query.category());
        }
        if (query.area() != null) {
            where.append(" AND a.slug = :area");
            params.put("area", query.area());
        }
        if (!query.tags().isEmpty()) {
            where.append(" AND EXISTS (SELECT 1 FROM place_tag pt JOIN tag t ON t.id = pt.tag_id"
                + " WHERE pt.place_id = p.id AND t.slug IN (:tags))");
            params.put("tags", query.tags());
        }
        if (query.ratingMin() != null) {
            where.append(" AND p.avg_rating >= :ratingMin");
            params.put("ratingMin", query.ratingMin());
        }
        if (query.indoor() != null) {
            where.append(" AND p.indoor = :indoor");
            params.put("indoor", query.indoor());
        }
        String outer = "";
        if (query.priceMax() != null) {
            outer = " WHERE COALESCE(c.price_from, 0) <= :priceMax";
            params.put("priceMax", query.priceMax());
        }
        String cte = "WITH c AS (SELECT " + CARD_COLUMNS + ", " + score + " AS score" + FROM_PUBLISHED + where + ") ";

        String order = switch (query.sort()) {
            case RELEVANCE -> query.q() != null
                ? "c.score DESC, c.avg_rating DESC, c.id"
                : "c.avg_rating DESC, c.review_count DESC, c.name, c.id";
            case RATING -> "c.avg_rating DESC, c.review_count DESC, c.name, c.id";
            case PRICE -> "COALESCE(c.price_from, 0), c.avg_rating DESC, c.id";
            case PRICE_DESC -> "COALESCE(c.price_from, 0) DESC, c.avg_rating DESC, c.id";
        };
        params.put("limit", query.size());
        params.put("offset", (long) query.page() * query.size());
        // Một truy vấn cho cả trang lẫn tổng; chỉ khi trang rỗng (vượt cuối) mới đếm riêng.
        long[] total = {0};
        List<PlaceCard> items = jdbc.sql(cte + "SELECT c.*, count(*) OVER () AS total FROM c" + outer
                + " ORDER BY " + order + " LIMIT :limit OFFSET :offset")
            .params(params)
            .query((rs, i) -> {
                total[0] = rs.getLong("total");
                return cardMapper(false).mapRow(rs, i).card();
            }).list();
        if (items.isEmpty() && query.page() > 0) {
            total[0] = jdbc.sql(cte + "SELECT count(*) FROM c" + outer).params(params).query(Long.class).single();
        }
        return new PageRows(items, total[0]);
    }

    // ---------- chi tiết ----------

    public Optional<DetailRow> findBySlug(String slug) {
        return jdbc.sql("SELECT " + CARD_COLUMNS + ", p.address, p.description,"
                + " p.images, p.highlights, p.tips" + FROM_PUBLISHED + " AND p.slug = :slug")
            .param("slug", slug)
            .query((rs, i) -> new DetailRow(cardMapper(false).mapRow(rs, i),
                rs.getString("address"), rs.getString("description"),
                textArray(rs, "images"), textArray(rs, "highlights"), textArray(rs, "tips")))
            .optional();
    }

    public List<PriceDto> prices(long placeId) {
        return jdbc.sql("SELECT price_type, label, min_vnd, max_vnd, surveyed_at FROM place_price"
                + " WHERE place_id = :id ORDER BY id")
            .param("id", placeId)
            .query((rs, i) -> new PriceDto(rs.getString("price_type"), rs.getString("label"),
                rs.getLong("min_vnd"), rs.getLong("max_vnd"), rs.getObject("surveyed_at", LocalDate.class)))
            .list();
    }

    public List<OpeningHoursDto> openingHours(long placeId) {
        return jdbc.sql("SELECT dow, open_time, close_time FROM opening_hours WHERE place_id = :id ORDER BY dow")
            .param("id", placeId)
            .query((rs, i) -> new OpeningHoursDto(rs.getInt("dow"),
                rs.getObject("open_time", LocalTime.class), rs.getObject("close_time", LocalTime.class)))
            .list();
    }

    /** Địa điểm khác trong bán kính `radiusKm`, gần nhất trước. */
    public List<PlaceCard> nearby(long placeId, double lat, double lng, double radiusKm, int limit) {
        return jdbc.sql("SELECT * FROM (SELECT " + CARD_COLUMNS + ", " + DISTANCE_KM + " AS distance_km"
                + FROM_PUBLISHED + " AND p.id <> :id) n WHERE n.distance_km <= :radius"
                + " ORDER BY n.distance_km, n.id LIMIT :limit")
            .param("id", placeId).param("lat", lat).param("lng", lng)
            .param("radius", radiusKm).param("limit", limit)
            .query(cardMapper(true)).list().stream().map(CardRow::card).toList();
    }

    /**
     * Chỉ lấy địa điểm cùng loại hoặc cùng khu vực (docs/API.md), có thể ít hơn `limit`. Ưu tiên cùng loại + cùng
     * khu vực, rồi cùng loại, rồi cùng khu vực, rồi rating; bỏ các id trong `excludeIds`.
     */
    public List<PlaceCard> similar(String category, long areaId, List<Long> excludeIds, int limit) {
        return jdbc.sql("SELECT " + CARD_COLUMNS + FROM_PUBLISHED + " AND p.id NOT IN (:exclude)"
                + " AND (p.category = :category OR p.area_id = :areaId)"
                + " ORDER BY (CASE WHEN p.category = :category THEN 2 ELSE 0 END"
                + " + CASE WHEN p.area_id = :areaId THEN 1 ELSE 0 END) DESC,"
                + " p.avg_rating DESC, p.review_count DESC, p.id LIMIT :limit")
            .param("exclude", excludeIds).param("category", category).param("areaId", areaId)
            .param("limit", limit)
            .query(cardMapper(false)).list().stream().map(CardRow::card).toList();
    }

    /** Thẻ của các địa điểm PUBLISHED theo id (thứ tự không bảo đảm; id không có thì bỏ qua). */
    public List<PlaceCard> findCardsByIds(java.util.Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("SELECT " + CARD_COLUMNS + FROM_PUBLISHED + " AND p.id IN (:ids)")
            .param("ids", ids)
            .query(cardMapper(false)).list().stream().map(CardRow::card).toList();
    }

    // ---------- gợi ý khi gõ ----------

    /** `q` đã chuẩn hoá; ưu tiên tên có một từ bắt đầu bằng `q` (không dấu), sau đó theo độ giống trigram. */
    public List<AutocompleteItem> autocomplete(String q, int limit) {
        useTrgmThreshold();
        // Escape \\ % _ sau khi bỏ dấu để ký tự đại diện của LIKE trong q chỉ còn là chữ thường.
        String pattern = "replace(replace(replace(lower(f_unaccent(:q)), '\\', '\\\\'), '%', '\\%'), '_', '\\_')";
        String prefix = "(' ' || lower(f_unaccent(p.name))) LIKE ('% ' || " + pattern + " || '%')";
        // ILIKE trên đúng biểu thức của idx_place_name_trgm để lọc sơ bằng index, rồi mới kiểm "đầu từ".
        String contains = "f_unaccent(p.name) ILIKE ('%' || " + pattern + " || '%')";
        return jdbc.sql("SELECT p.id, p.slug, p.name, a.slug AS area_slug, a.name AS area_name"
                + FROM_PUBLISHED + " AND ((" + contains + " AND " + prefix + ") OR " + TRGM_MATCH + ")"
                + " ORDER BY (" + prefix + ") DESC, " + TRGM + " DESC, p.avg_rating DESC, p.id LIMIT :limit")
            .param("q", q).param("limit", limit)
            .query((rs, i) -> new AutocompleteItem(rs.getLong("id"), rs.getString("slug"), rs.getString("name"),
                new AreaRef(rs.getString("area_slug"), rs.getString("area_name"))))
            .list();
    }

    /** Đặt ngưỡng cho toán tử `<%` trong transaction hiện tại (is_local = true, không rò sang kết nối khác). */
    private void useTrgmThreshold() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Tìm kiếm trigram phải chạy trong transaction");
        }
        jdbc.sql("SELECT set_config('pg_trgm.word_similarity_threshold', :t, true)")
            .param("t", Double.toString(TRGM_THRESHOLD)).query(String.class).single();
    }

    // ---------- ánh xạ ----------

    private static RowMapper<CardRow> cardMapper(boolean withDistance) {
        return (rs, i) -> {
            Double distance = withDistance ? Math.round(rs.getDouble("distance_km") * 10) / 10.0 : null;
            PlaceCard card = new PlaceCard(
                rs.getLong("id"), rs.getString("slug"), rs.getString("name"), rs.getString("category"),
                new AreaRef(rs.getString("area_slug"), rs.getString("area_name")), rs.getString("image_url"),
                rs.getDouble("avg_rating"), rs.getInt("review_count"), rs.getObject("price_from", Long.class),
                textArray(rs, "tags"), rs.getInt("avg_visit_minutes"), rs.getBoolean("indoor"), null, null,
                rs.getDouble("lat"), rs.getDouble("lng"), distance);
            return new CardRow(card, rs.getLong("area_id"), rs.getDouble("lat"), rs.getDouble("lng"));
        };
    }

    private static List<String> textArray(ResultSet rs, String column) throws SQLException {
        Array arr = rs.getArray(column);
        if (arr == null) return List.of();
        try {
            return Arrays.asList((String[]) arr.getArray());
        } finally {
            arr.free();
        }
    }
}
