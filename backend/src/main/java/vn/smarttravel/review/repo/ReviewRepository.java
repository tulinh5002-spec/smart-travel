package vn.smarttravel.review.repo;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.smarttravel.review.dto.ReviewDtos.Author;
import vn.smarttravel.review.dto.ReviewDtos.ReviewDto;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/** Truy vấn review. `me = -1` nghĩa là khách (không có user nào id -1). */
@Repository
public class ReviewRepository {

    public enum Sort {
        NEW("r.created_at DESC, r.id DESC"),
        HIGH("r.rating DESC, r.created_at DESC, r.id DESC"),
        LOW("r.rating ASC, r.created_at DESC, r.id DESC");

        final String orderBy;

        Sort(String orderBy) {
            this.orderBy = orderBy;
        }
    }

    /** Dòng review cần cho kiểm tra quyền (sửa/xoá/báo cáo). */
    public record ReviewRef(long id, long placeId, long userId, String status) {}

    private static final String COLUMNS = """
        r.id, r.rating, r.content, r.created_at, r.updated_at, u.id AS author_id, u.display_name,
        r.user_id = :me AS mine""";

    private final JdbcClient jdbc;

    public ReviewRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Review hiển thị của địa điểm + review của chính người gọi (kể cả đã bị ẩn, để họ vẫn sửa/xoá được).
     * Review của người gọi luôn đứng đầu trang 0, để FE biết đã viết hay chưa mà không cần tìm qua các trang.
     */
    public List<ReviewDto> page(long placeId, long me, Sort sort, int limit, long offset) {
        return jdbc.sql("SELECT " + COLUMNS + """
                 FROM review r JOIN app_user u ON u.id = r.user_id
                WHERE r.place_id = :placeId AND (r.status = 'VISIBLE' OR r.user_id = :me)
                ORDER BY (r.user_id = :me) DESC, """ + sort.orderBy + " LIMIT :limit OFFSET :offset")
            .param("placeId", placeId).param("me", me).param("limit", limit).param("offset", offset)
            .query((rs, i) -> map(rs.getLong("id"), rs.getInt("rating"), rs.getString("content"),
                rs.getTimestamp("created_at"), rs.getTimestamp("updated_at"), rs.getLong("author_id"),
                rs.getString("display_name"), rs.getBoolean("mine")))
            .list();
    }

    public long count(long placeId, long me) {
        return jdbc.sql("SELECT count(*) FROM review r WHERE r.place_id = :placeId AND (r.status = 'VISIBLE' OR r.user_id = :me)")
            .param("placeId", placeId).param("me", me)
            .query(Long.class).single();
    }

    public Optional<ReviewDto> find(long id, long me) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM review r JOIN app_user u ON u.id = r.user_id WHERE r.id = :id")
            .param("id", id).param("me", me)
            .query((rs, i) -> map(rs.getLong("id"), rs.getInt("rating"), rs.getString("content"),
                rs.getTimestamp("created_at"), rs.getTimestamp("updated_at"), rs.getLong("author_id"),
                rs.getString("display_name"), rs.getBoolean("mine")))
            .optional();
    }

    public Optional<ReviewRef> ref(long id) {
        return jdbc.sql("SELECT id, place_id, user_id, status FROM review WHERE id = :id")
            .param("id", id)
            .query((rs, i) -> new ReviewRef(rs.getLong("id"), rs.getLong("place_id"), rs.getLong("user_id"),
                rs.getString("status")))
            .optional();
    }

    public boolean placePublished(long placeId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM place WHERE id = :id AND status = 'PUBLISHED')")
            .param("id", placeId).query(Boolean.class).single();
    }

    /**
     * Khoá dòng place đến hết transaction: mọi thao tác ghi review của cùng địa điểm chạy tuần tự, nên lệnh
     * tính lại rating (snapshot mới mỗi câu lệnh ở READ COMMITTED) luôn thấy các review đã commit trước đó.
     */
    public boolean lockPlace(long placeId, boolean publishedOnly) {
        return jdbc.sql("SELECT id FROM place WHERE id = :id" + (publishedOnly ? " AND status = 'PUBLISHED'" : "") + " FOR UPDATE")
            .param("id", placeId).query(Long.class).optional().isPresent();
    }

    public long insert(long placeId, long userId, int rating, String content) {
        return jdbc.sql("INSERT INTO review (place_id, user_id, rating, content) VALUES (:p, :u, :r, :c) RETURNING id")
            .param("p", placeId).param("u", userId).param("r", rating).param("c", content)
            .query(Long.class).single();
    }

    public void update(long id, int rating, String content) {
        jdbc.sql("UPDATE review SET rating = :r, content = :c, updated_at = now() WHERE id = :id")
            .param("id", id).param("r", rating).param("c", content).update();
    }

    public void delete(long id) {
        jdbc.sql("DELETE FROM review WHERE id = :id").param("id", id).update();
    }

    /** Ghi báo cáo; false nếu user này đã báo cáo review này rồi. */
    public boolean insertReport(long reviewId, long userId, String reason) {
        return jdbc.sql("""
                INSERT INTO review_report (review_id, user_id, reason) VALUES (:r, :u, :reason)
                ON CONFLICT (review_id, user_id) DO NOTHING""")
            .param("r", reviewId).param("u", userId).param("reason", reason)
            .update() == 1;
    }

    /**
     * Tăng số báo cáo; đạt ngưỡng thì ẩn. Trả về true nếu review vừa chuyển sang HIDDEN — người gọi đã chắc review
     * đang VISIBLE (giữ khoá), nên HIDDEN sau lệnh này luôn là chuyển mới, kể cả khi admin từng bỏ ẩn mà vẫn giữ
     * report_count ≥ ngưỡng.
     */
    public boolean incrementReports(long reviewId, int hideThreshold) {
        return Boolean.TRUE.equals(jdbc.sql("""
                UPDATE review SET report_count = report_count + 1,
                       status = CASE WHEN report_count + 1 >= :t THEN 'HIDDEN' ELSE status END
                 WHERE id = :id
                RETURNING status = 'HIDDEN'""")
            .param("id", reviewId).param("t", hideThreshold)
            .query(Boolean.class).single());
    }

    /** Tính lại avg_rating/review_count từ các review VISIBLE (docs/TECH.md: cùng transaction, không cần event). */
    public void recomputeRating(long placeId) {
        jdbc.sql("""
                UPDATE place p SET avg_rating = s.avg, review_count = s.cnt
                  FROM (SELECT COALESCE(round(avg(rating), 2), 0) AS avg, count(*) AS cnt
                          FROM review WHERE place_id = :id AND status = 'VISIBLE') s
                 WHERE p.id = :id""")
            .param("id", placeId).update();
    }

    private static ReviewDto map(long id, int rating, String content, Timestamp created, Timestamp updated,
                                 long authorId, String displayName, boolean mine) {
        return new ReviewDto(id, rating, content, new Author(authorId, displayName),
            created.toInstant(), updated.toInstant(), mine);
    }
}
