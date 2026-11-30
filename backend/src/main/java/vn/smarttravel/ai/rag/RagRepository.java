package vn.smarttravel.ai.rag;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.smarttravel.ai.rag.ChunkBuilder.Hours;
import vn.smarttravel.ai.rag.ChunkBuilder.PlaceDoc;
import vn.smarttravel.ai.rag.ChunkBuilder.Price;
import vn.smarttravel.ai.rag.ChunkBuilder.ReviewDoc;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Đọc dữ liệu nguồn cho RAG và ghi bảng `rag_chunk` (ADR 0002). */
@Repository
public class RagRepository {

    private final JdbcClient jdbc;

    public RagRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ---------- nguồn ----------

    /** Địa điểm PUBLISHED; {@code placeId} null = tất cả. */
    public List<PlaceDoc> publishedPlaces(Long placeId) {
        return placeId == null ? publishedPlaces(null, true) : publishedPlaces(List.of(placeId), false);
    }

    /** Địa điểm PUBLISHED có id trong {@code ids} (chat: FACTS), sắp theo id. */
    public List<PlaceDoc> placesByIds(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : publishedPlaces(ids, false);
    }

    private List<PlaceDoc> publishedPlaces(Collection<Long> ids, boolean all) {
        String filter = all ? "" : " AND p.id IN (:ids)";
        var spec = jdbc.sql("""
                SELECT p.id, p.name, p.category, a.name AS area_name, p.address, p.description, p.highlights, p.tips,
                       ARRAY(SELECT t.name FROM place_tag pt JOIN tag t ON t.id = pt.tag_id
                             WHERE pt.place_id = p.id ORDER BY t.name) AS tags
                FROM place p JOIN area a ON a.id = p.area_id
                WHERE p.status = 'PUBLISHED'""" + filter + " ORDER BY p.id");
        if (!all) spec = spec.param("ids", ids);
        List<PlaceDoc> base = spec.query((rs, i) -> new PlaceDoc(rs.getLong("id"), rs.getString("name"),
            rs.getString("category"), rs.getString("area_name"), rs.getString("address"),
            textArray(rs, "tags"), List.of(), List.of(), rs.getString("description"),
            textArray(rs, "highlights"), textArray(rs, "tips"))).list();
        if (base.isEmpty()) return base;
        List<Long> found = base.stream().map(PlaceDoc::id).toList();
        Map<Long, List<Hours>> hours = new HashMap<>();
        jdbc.sql("SELECT place_id, dow, open_time, close_time FROM opening_hours WHERE place_id IN (:ids)"
                + " ORDER BY place_id, dow")
            .param("ids", found)
            .query(rs -> {
                hours.computeIfAbsent(rs.getLong("place_id"), k -> new ArrayList<>()).add(new Hours(rs.getInt("dow"),
                    rs.getTime("open_time").toLocalTime(), rs.getTime("close_time").toLocalTime()));
            });
        Map<Long, List<Price>> prices = new HashMap<>();
        jdbc.sql("SELECT place_id, price_type, label, min_vnd, max_vnd, surveyed_at FROM place_price"
                + " WHERE place_id IN (:ids)"
                + " ORDER BY place_id, id")
            .param("ids", found)
            .query(rs -> {
                prices.computeIfAbsent(rs.getLong("place_id"), k -> new ArrayList<>()).add(new Price(
                    rs.getString("price_type"), rs.getString("label"), rs.getLong("min_vnd"), rs.getLong("max_vnd"),
                    rs.getDate("surveyed_at").toLocalDate()));
            });
        return base.stream().map(p -> new PlaceDoc(p.id(), p.name(), p.category(), p.areaName(), p.address(),
            p.tags(), hours.getOrDefault(p.id(), List.of()), prices.getOrDefault(p.id(), List.of()),
            p.description(), p.highlights(), p.tips())).toList();
    }

    public record ReviewSource(long placeId, String placeName, double avgRating, int reviewCount,
                               List<ReviewDoc> recent) {}

    /**
     * Review VISIBLE chưa bị báo cáo của các địa điểm PUBLISHED, mới nhất trước, tối đa
     * {@link ChunkBuilder#REVIEW_RECENT_POOL} mỗi địa điểm. Địa điểm không có review hợp lệ thì không có mặt.
     */
    public List<ReviewSource> reviewSources(Long placeId) {
        String filter = placeId == null ? "" : " AND p.id = :id";
        var spec = jdbc.sql("""
                SELECT p.id AS place_id, p.name, p.avg_rating, p.review_count, r.id, r.rating, r.content
                FROM place p
                JOIN LATERAL (SELECT r.id, r.rating, r.content, r.created_at FROM review r
                              WHERE r.place_id = p.id AND r.status = 'VISIBLE' AND r.report_count = 0
                              ORDER BY r.created_at DESC, r.id DESC LIMIT :pool) r ON true
                WHERE p.status = 'PUBLISHED'""" + filter + " ORDER BY p.id, r.created_at DESC, r.id DESC")
            .param("pool", ChunkBuilder.REVIEW_RECENT_POOL);
        if (placeId != null) spec = spec.param("id", placeId);
        Map<Long, ReviewSource> out = new LinkedHashMap<>();
        spec.query(rs -> {
            long pid = rs.getLong("place_id");
            String name = rs.getString("name");
            double avg = rs.getDouble("avg_rating");
            int count = rs.getInt("review_count");
            out.computeIfAbsent(pid, k -> new ReviewSource(pid, name, avg, count, new ArrayList<>()))
                .recent().add(new ReviewDoc(rs.getLong("id"), rs.getInt("rating"), rs.getString("content")));
        });
        return List.copyOf(out.values());
    }

    // ---------- rag_chunk ----------

    /**
     * Thêm hoặc cập nhật theo `source_key`. Nội dung đổi (hash khác) thì xoá vector để embed lại; giống hệt thì
     * không ghi. Địa điểm vừa bị xoá sau lúc đọc nguồn thì bỏ qua (không lỗi khoá ngoại làm hỏng cả lượt).
     * Trả về true khi có ghi.
     */
    public boolean upsert(RagChunk c) {
        return jdbc.sql("""
                INSERT INTO rag_chunk (place_id, source_type, source_key, content, content_hash)
                SELECT CAST(:placeId AS bigint), :type, :key, :content, :hash
                WHERE CAST(:placeId AS bigint) IS NULL
                   OR EXISTS (SELECT 1 FROM place WHERE id = CAST(:placeId AS bigint))
                ON CONFLICT (source_key) DO UPDATE SET
                    place_id = EXCLUDED.place_id, source_type = EXCLUDED.source_type,
                    content = EXCLUDED.content, content_hash = EXCLUDED.content_hash,
                    embedding = CASE WHEN rag_chunk.content_hash = EXCLUDED.content_hash
                                     THEN rag_chunk.embedding END,
                    updated_at = now()
                WHERE rag_chunk.content_hash <> EXCLUDED.content_hash
                   OR rag_chunk.place_id IS DISTINCT FROM EXCLUDED.place_id
                   OR rag_chunk.source_type <> EXCLUDED.source_type""")
            .param("placeId", c.placeId())
            .param("type", c.sourceType())
            .param("key", c.sourceKey())
            .param("content", c.content())
            .param("hash", c.contentHash())
            .update() > 0;
    }

    /** Xoá mọi chunk không nằm trong {@code keep} (đồng bộ toàn bộ). */
    public int deleteAllExcept(Collection<String> keep) {
        if (keep.isEmpty()) return jdbc.sql("DELETE FROM rag_chunk").update();
        return jdbc.sql("DELETE FROM rag_chunk WHERE source_key <> ALL (:keep)")
            .param("keep", keep.toArray(String[]::new))
            .update();
    }

    /** Xoá chunk của một địa điểm không nằm trong {@code keep}. */
    public int deletePlaceExcept(long placeId, Collection<String> keep) {
        return jdbc.sql("DELETE FROM rag_chunk WHERE place_id = :id AND source_key <> ALL (:keep)")
            .param("id", placeId)
            .param("keep", keep.toArray(String[]::new))
            .update();
    }

    public record Pending(long id, String content, String contentHash) {}

    public List<Pending> pending(int limit) {
        return jdbc.sql("SELECT id, content, content_hash FROM rag_chunk WHERE embedding IS NULL ORDER BY id LIMIT :n")
            .param("n", limit)
            .query((rs, i) -> new Pending(rs.getLong("id"), rs.getString("content"), rs.getString("content_hash")))
            .list();
    }

    /** Chỉ ghi khi nội dung chưa đổi kể từ lúc đọc (tránh ghi vector cũ lên nội dung mới). */
    public boolean setEmbedding(long id, String contentHash, float[] vector) {
        return jdbc.sql("UPDATE rag_chunk SET embedding = CAST(:v AS vector)"
                + " WHERE id = :id AND content_hash = :hash AND embedding IS NULL")
            .param("v", vectorLiteral(vector))
            .param("id", id)
            .param("hash", contentHash)
            .update() > 0;
    }

    public record Counts(long chunks, long pending) {}

    public Counts counts() {
        return jdbc.sql("SELECT count(*) AS chunks, count(*) FILTER (WHERE embedding IS NULL) AS pending FROM rag_chunk")
            .query((rs, i) -> new Counts(rs.getLong("chunks"), rs.getLong("pending")))
            .single();
    }

    public static String vectorLiteral(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 10).append('[');
        for (int i = 0; i < v.length; i++) {
            if (!Float.isFinite(v[i])) throw new IllegalArgumentException("Vector có giá trị không hữu hạn");
            if (i > 0) sb.append(',');
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }

    private static List<String> textArray(ResultSet rs, String col) throws SQLException {
        Array a = rs.getArray(col);
        if (a == null) return List.of();
        return Arrays.asList((String[]) a.getArray());
    }
}
