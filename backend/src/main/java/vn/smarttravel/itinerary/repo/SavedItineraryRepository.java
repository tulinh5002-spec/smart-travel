package vn.smarttravel.itinerary.repo;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.ItinerarySummary;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Bảng {@code itinerary}: TripPlan lưu nguyên khối dạng jsonb (docs/TECH.md). */
@Repository
public class SavedItineraryRepository {

    /** Một dòng đầy đủ; {@code planJson} là TripPlan đã tính lại khi lưu. */
    public record Row(long id, long userId, String title, String mode, int version, String shareToken,
                      java.time.Instant createdAt, java.time.Instant updatedAt, String planJson) {}

    private final JdbcClient jdbc;

    public SavedItineraryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long countByUser(long userId) {
        return jdbc.sql("SELECT count(*) FROM itinerary WHERE user_id = :u").param("u", userId)
            .query(Long.class).single();
    }

    /**
     * Khoá dòng user trong transaction để hai lần lưu song song không cùng lọt qua giới hạn số lộ trình.
     * Trả false khi user không còn (token còn hạn của tài khoản đã xoá).
     */
    public boolean lockUser(long userId) {
        return jdbc.sql("SELECT id FROM app_user WHERE id = :u FOR UPDATE").param("u", userId).query(Long.class)
            .optional().isPresent();
    }

    public long insert(long userId, String title, String mode, LocalDate startDate, int days, long budgetVnd,
                       String planJson) {
        return jdbc.sql("""
                INSERT INTO itinerary (user_id, title, mode, start_date, days, budget_vnd, plan)
                VALUES (:u, :title, :mode, :start, :days, :budget, CAST(:plan AS jsonb))
                RETURNING id""")
            .param("u", userId).param("title", title).param("mode", mode).param("start", startDate)
            .param("days", days).param("budget", budgetVnd).param("plan", planJson)
            .query(Long.class).single();
    }

    private static final String SELECT_ROW = """
        SELECT id, user_id, title, mode, version, share_token, created_at, updated_at, plan::text AS plan
          FROM itinerary""";

    private static Row row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Row(rs.getLong("id"), rs.getLong("user_id"), rs.getString("title"),
            rs.getString("mode"), rs.getInt("version"), rs.getString("share_token"),
            rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant(),
            rs.getString("plan"));
    }

    public Optional<Row> findById(long id) {
        return jdbc.sql(SELECT_ROW + " WHERE id = :id").param("id", id).query(SavedItineraryRepository::row).optional();
    }

    public Optional<Row> findByShareToken(String token) {
        return jdbc.sql(SELECT_ROW + " WHERE share_token = :t").param("t", token)
            .query(SavedItineraryRepository::row).optional();
    }

    /**
     * Đọc dòng nguồn để sao chép và giữ khoá FOR SHARE tới hết transaction: xoá / tắt chia sẻ chạy song song phải chờ,
     * nên bản sao không được tạo từ lộ trình vừa bị xoá hoặc link vừa bị tắt.
     */
    public Optional<Row> findByIdForCopy(long id) {
        return jdbc.sql(SELECT_ROW + " WHERE id = :id FOR SHARE").param("id", id)
            .query(SavedItineraryRepository::row).optional();
    }

    public Optional<Row> findByShareTokenForCopy(String token) {
        return jdbc.sql(SELECT_ROW + " WHERE share_token = :t FOR SHARE").param("t", token)
            .query(SavedItineraryRepository::row).optional();
    }

    /** Có lộ trình {@code id} của {@code userId} không (phân biệt 404 với 409 khi cập nhật theo version thất bại). */
    public boolean existsForUser(long id, long userId) {
        return jdbc.sql("SELECT 1 FROM itinerary WHERE id = :id AND user_id = :u").param("id", id).param("u", userId)
            .query(Integer.class).optional().isPresent();
    }

    /** Ghi đè nội dung khi {@code version} còn khớp (khoá lạc quan); trả số dòng đã sửa (0 = không thấy hoặc lệch). */
    public int update(long id, long userId, int version, String title, String mode, LocalDate startDate, int days,
                      long budgetVnd, String planJson) {
        return jdbc.sql("""
                UPDATE itinerary
                   SET title = :title, mode = :mode, start_date = :start, days = :days, budget_vnd = :budget,
                       plan = CAST(:plan AS jsonb), version = version + 1, updated_at = now()
                 WHERE id = :id AND user_id = :u AND version = :v""")
            .param("title", title).param("mode", mode).param("start", startDate).param("days", days)
            .param("budget", budgetVnd).param("plan", planJson)
            .param("id", id).param("u", userId).param("v", version)
            .update();
    }

    /** Đổi tên khi {@code version} còn khớp; trả số dòng đã sửa. */
    public int rename(long id, long userId, int version, String title) {
        return jdbc.sql("""
                UPDATE itinerary SET title = :title, version = version + 1, updated_at = now()
                 WHERE id = :id AND user_id = :u AND version = :v""")
            .param("title", title).param("id", id).param("u", userId).param("v", version)
            .update();
    }

    public int delete(long id, long userId) {
        return jdbc.sql("DELETE FROM itinerary WHERE id = :id AND user_id = :u").param("id", id).param("u", userId)
            .update();
    }

    /**
     * Bật chia sẻ: giữ token cũ nếu đã bật (link đã gửi đi vẫn dùng được), không thì đặt {@code newToken}.
     * Không đổi version / updated_at vì nội dung lộ trình không đổi. Rỗng khi không phải lộ trình của user.
     */
    public Optional<String> enableShare(long id, long userId, String newToken) {
        return jdbc.sql("""
                UPDATE itinerary SET share_token = COALESCE(share_token, :t)
                 WHERE id = :id AND user_id = :u RETURNING share_token""")
            .param("t", newToken).param("id", id).param("u", userId)
            .query(String.class).optional();
    }

    public int disableShare(long id, long userId) {
        return jdbc.sql("UPDATE itinerary SET share_token = NULL WHERE id = :id AND user_id = :u")
            .param("id", id).param("u", userId).update();
    }

    /** Bản sao (nhân bản / "Tạo bản sao cho tôi"): chép nội dung sang {@code userId}, không chép link chia sẻ. */
    public Optional<Long> insertCopy(long sourceId, long userId, String title) {
        return jdbc.sql("""
                INSERT INTO itinerary (user_id, title, mode, start_date, days, budget_vnd, plan)
                SELECT :u, :title, mode, start_date, days, budget_vnd, plan FROM itinerary WHERE id = :src
                RETURNING id""")
            .param("u", userId).param("title", title).param("src", sourceId)
            .query(Long.class).optional();
    }

    /** Mới sửa trước. Ảnh bìa = ảnh của điểm tham quan đầu tiên có ảnh, không có thì ảnh khách sạn. */
    public List<ItinerarySummary> listByUser(long userId) {
        return jdbc.sql("""
                SELECT id, title, mode, start_date, days, updated_at, share_token IS NOT NULL AS shared,
                       COALESCE((plan #>> '{totals,grand}')::bigint, 0) AS grand,
                       COALESCE(
                         jsonb_path_query_first(plan,
                           '$.days[*].items[*] ? (@.type == "VISIT" && @.place.imageUrl != null).place.imageUrl') #>> '{}',
                         plan #>> '{hotel,imageUrl}') AS cover
                  FROM itinerary WHERE user_id = :u
                 ORDER BY updated_at DESC, id DESC""")
            .param("u", userId)
            .query((rs, i) -> new ItinerarySummary(rs.getLong("id"), rs.getString("title"), rs.getString("mode"),
                rs.getObject("start_date", LocalDate.class), rs.getInt("days"), rs.getLong("grand"),
                rs.getString("cover"), rs.getBoolean("shared"), rs.getTimestamp("updated_at").toInstant()))
            .list();
    }
}
