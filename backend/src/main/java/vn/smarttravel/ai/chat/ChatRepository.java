package vn.smarttravel.ai.chat;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.smarttravel.ai.chat.PriceAudit.Range;
import vn.smarttravel.ai.rag.RagRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Bảng `chat_session`/`chat_message` và các truy vấn tra cứu cho pipeline chat (docs/TECH.md 7.3). */
@Repository
public class ChatRepository {

    /** Chỉ chunk của bài guide hoặc của địa điểm đang PUBLISHED. */
    private static final String VISIBLE_CHUNK = " (c.place_id IS NULL OR EXISTS (SELECT 1 FROM place p"
        + " WHERE p.id = c.place_id AND p.status = 'PUBLISHED'))";

    private final JdbcClient jdbc;

    public ChatRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ---------- phiên / tin nhắn ----------

    /** {@code userId} null = phiên của khách. */
    public record SessionRow(UUID id, Long userId) {}

    public record MessageRow(long id, String role, String content, String sourcesJson) {}

    public boolean userExists(long userId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM app_user WHERE id = :id)").param("id", userId)
            .query(Boolean.class).single();
    }

    public Optional<SessionRow> session(UUID id) {
        return jdbc.sql("SELECT id, user_id FROM chat_session WHERE id = :id")
            .param("id", id)
            .query((rs, i) -> new SessionRow(rs.getObject("id", UUID.class), (Long) rs.getObject("user_id")))
            .optional();
    }

    public void createSession(UUID id, Long userId) {
        jdbc.sql("INSERT INTO chat_session (id, user_id) VALUES (:id, :u)")
            .param("id", id).param("u", userId).update();
    }

    /** Thêm tin nhắn và đẩy `updated_at` của phiên. {@code replyTo}: id câu hỏi (tin ASSISTANT), null với tin USER. */
    public long insertMessage(UUID sessionId, String role, String content, String sourcesJson, String metaJson,
                              Long replyTo) {
        long id = jdbc.sql("""
                INSERT INTO chat_message (session_id, role, content, sources, meta, reply_to)
                VALUES (:s, :role, :content, CAST(:sources AS jsonb), CAST(:meta AS jsonb), :replyTo) RETURNING id""")
            .param("s", sessionId).param("role", role).param("content", content)
            .param("sources", sourcesJson).param("meta", metaJson).param("replyTo", replyTo)
            .query(Long.class).single();
        jdbc.sql("UPDATE chat_session SET updated_at = now() WHERE id = :s").param("s", sessionId).update();
        return id;
    }

    /**
     * {@code questions} câu hỏi gần nhất của phiên, cũ → mới, mỗi câu hỏi kèm ngay sau nó câu trả lời mới nhất của
     * chính nó (theo `reply_to`; câu hỏi chưa có trả lời thì đứng một mình).
     */
    public List<MessageRow> recentTurns(UUID sessionId, int questions) {
        List<MessageRow> asked = jdbc.sql("""
                SELECT id, role, content, sources::text AS sources FROM chat_message
                WHERE session_id = :s AND role = 'USER' ORDER BY id DESC LIMIT :n""")
            .param("s", sessionId).param("n", questions)
            .query(ChatRepository::messageRow).list();
        if (asked.isEmpty()) return List.of();
        Map<Long, MessageRow> answers = new HashMap<>();
        jdbc.sql("""
                SELECT DISTINCT ON (reply_to) id, role, content, sources::text AS sources, reply_to FROM chat_message
                WHERE session_id = :s AND role = 'ASSISTANT' AND reply_to IN (:ids)
                ORDER BY reply_to, id DESC""")
            .param("s", sessionId).param("ids", asked.stream().map(MessageRow::id).toList())
            .query(rs -> {
                answers.put(rs.getLong("reply_to"), messageRow(rs, 0));
            });
        List<MessageRow> out = new ArrayList<>();
        for (int i = asked.size() - 1; i >= 0; i--) {
            MessageRow q = asked.get(i);
            out.add(q);
            MessageRow a = answers.get(q.id());
            if (a != null) out.add(a);
        }
        return out;
    }

    private static MessageRow messageRow(ResultSet rs, int i) throws SQLException {
        return new MessageRow(rs.getLong("id"), rs.getString("role"), rs.getString("content"),
            rs.getString("sources"));
    }

    /** Khoá dòng phiên tới hết transaction: các lần lưu câu trả lời của cùng phiên chạy lần lượt. */
    public void lockSession(UUID sessionId) {
        jdbc.sql("SELECT id FROM chat_session WHERE id = :s FOR UPDATE").param("s", sessionId).query().listOfRows();
    }

    /** Xoá các câu trả lời của đúng câu hỏi {@code questionId} (`reply_to`); câu trả lời của câu hỏi khác giữ nguyên. */
    public int deleteAnswersOf(UUID sessionId, long questionId) {
        return jdbc.sql("DELETE FROM chat_message WHERE session_id = :s AND role = 'ASSISTANT' AND reply_to = :q")
            .param("s", sessionId).param("q", questionId).update();
    }

    // ---------- lịch sử phiên (D15) ----------

    public record SessionSummaryRow(UUID id, String title, java.time.OffsetDateTime updatedAt) {}

    /** Một lượt: câu hỏi + câu trả lời MỚI NHẤT của chính nó theo `reply_to` (các cột a_* null nếu chưa có trả lời). */
    public record TurnRow(long qId, String qContent, java.time.OffsetDateTime qCreatedAt,
                          Long aId, String aContent, String aSourcesJson, String aMetaJson,
                          java.time.OffsetDateTime aCreatedAt) {}

    /**
     * Phiên của user, mới cập nhật trước. Tên = tên tự đặt, không có thì câu hỏi đầu (gộp khoảng trắng, ≤ 60 ký tự);
     * phiên chưa có câu hỏi nào (BE chỉ tạo phiên cùng câu hỏi đầu) không hiện.
     */
    public List<SessionSummaryRow> sessionsOf(long userId, int limit) {
        return jdbc.sql("""
                SELECT s.id, COALESCE(s.title, left(regexp_replace(btrim(q.content), '\\s+', ' ', 'g'), 60)) AS title,
                       s.updated_at
                FROM chat_session s
                JOIN LATERAL (SELECT content FROM chat_message m WHERE m.session_id = s.id AND m.role = 'USER'
                              ORDER BY m.id LIMIT 1) q ON true
                WHERE s.user_id = :u
                ORDER BY s.updated_at DESC, s.id
                LIMIT :n""")
            .param("u", userId).param("n", limit)
            .query((rs, i) -> new SessionSummaryRow(rs.getObject("id", UUID.class), rs.getString("title"),
                rs.getObject("updated_at", java.time.OffsetDateTime.class)))
            .list();
    }

    /** {@code limit} câu hỏi gần nhất của phiên (cũ → mới), mỗi câu kèm câu trả lời mới nhất theo `reply_to`. */
    public List<TurnRow> turns(UUID sessionId, int limit) {
        return jdbc.sql("""
                SELECT q.id AS q_id, q.content AS q_content, q.created_at AS q_created,
                       a.id AS a_id, a.content AS a_content, a.sources::text AS a_sources, a.meta::text AS a_meta,
                       a.created_at AS a_created
                FROM (SELECT id, content, created_at FROM chat_message
                      WHERE session_id = :s AND role = 'USER' ORDER BY id DESC LIMIT :n) q
                LEFT JOIN LATERAL (SELECT id, content, sources, meta, created_at FROM chat_message
                                   WHERE session_id = :s AND role = 'ASSISTANT' AND reply_to = q.id
                                   ORDER BY id DESC LIMIT 1) a ON true
                ORDER BY q.id""")
            .param("s", sessionId).param("n", limit)
            .query((rs, i) -> new TurnRow(rs.getLong("q_id"), rs.getString("q_content"),
                rs.getObject("q_created", java.time.OffsetDateTime.class), (Long) rs.getObject("a_id"),
                rs.getString("a_content"), rs.getString("a_sources"), rs.getString("a_meta"),
                rs.getObject("a_created", java.time.OffsetDateTime.class)))
            .list();
    }

    public void renameSession(UUID sessionId, String title) {
        jdbc.sql("UPDATE chat_session SET title = :t WHERE id = :s").param("t", title).param("s", sessionId).update();
    }

    /** Xoá phiên (tin nhắn xoá theo FK cascade). */
    public int deleteSession(UUID sessionId) {
        return jdbc.sql("DELETE FROM chat_session WHERE id = :s").param("s", sessionId).update();
    }

    public int deleteSessionsOf(long userId) {
        return jdbc.sql("DELETE FROM chat_session WHERE user_id = :u").param("u", userId).update();
    }

    // ---------- tra cứu ----------

    /**
     * Địa điểm PUBLISHED được câu hỏi nhắc tên: {@code word_similarity(tên không dấu, câu hỏi) ≥ threshold}, giống
     * nhất trước. {@code plainQuestion} đã bỏ dấu (ChatText.plain).
     */
    public List<Long> placesNamedIn(String plainQuestion, double threshold, int limit) {
        // Tên ≤ 2 từ phải có NGUYÊN tên trong câu: "Chợ Hàn" khớp "sông Hàn"/"Han River", "Cầu Rồng" khớp
        // "đường rộng" ở word_similarity ≥ 0,5 (review D14 vòng 5).
        return jdbc.sql("""
                WITH n AS (SELECT p.id, p.avg_rating, lower(f_unaccent(p.name)) AS name,
                                  trim(regexp_replace(lower(f_unaccent(p.name)), '[^a-z0-9]+', ' ', 'g')) AS words
                           FROM place p WHERE p.status = 'PUBLISHED')
                SELECT n.id FROM n
                WHERE word_similarity(n.name, :q) >= :t
                  AND (array_length(string_to_array(n.words, ' '), 1) > 2
                       OR (' ' || :q || ' ') LIKE ('% ' || n.words || ' %'))
                ORDER BY word_similarity(n.name, :q) DESC, n.avg_rating DESC, n.id
                LIMIT :n""")
            .param("q", plainQuestion).param("t", threshold).param("n", limit)
            .query(Long.class).list();
    }

    /** Slug khu vực có tên (không dấu) xuất hiện nguyên từ trong câu hỏi, tên dài trước. */
    public Optional<String> areaNamedIn(String plainQuestion) {
        return jdbc.sql("""
                SELECT slug FROM area
                WHERE (' ' || :q || ' ') LIKE ('% ' || lower(f_unaccent(name)) || ' %')
                ORDER BY length(name) DESC, id LIMIT 1""")
            .param("q", plainQuestion)
            .query(String.class).optional();
    }

    /** Gợi ý: địa điểm PUBLISHED theo loại (và khu vực nếu có), điểm đánh giá cao trước, trừ {@code excludeIds}. */
    public List<Long> topRated(String category, String areaSlug, Collection<Long> excludeIds, int limit) {
        return jdbc.sql("""
                SELECT p.id FROM place p JOIN area a ON a.id = p.area_id
                WHERE p.status = 'PUBLISHED'
                  AND (CAST(:cat AS text) IS NULL OR p.category = :cat)
                  AND (CAST(:area AS text) IS NULL OR a.slug = :area)
                  AND NOT (p.id = ANY (CAST(:ex AS bigint[])))
                ORDER BY p.avg_rating DESC, p.review_count DESC, p.id
                LIMIT :n""")
            .param("cat", category).param("area", areaSlug)
            .param("ex", excludeIds.toArray(Long[]::new)).param("n", limit)
            .query(Long.class).list();
    }

    public record ChunkRow(long id, Long placeId, String sourceType, String content) {}

    /** id chunk gần {@code vector} nhất (cosine), chỉ chunk đã có vector. */
    public List<Long> vectorSearch(float[] vector, int limit) {
        return jdbc.sql("SELECT c.id FROM rag_chunk c WHERE c.embedding IS NOT NULL AND" + VISIBLE_CHUNK
                + " ORDER BY c.embedding <=> CAST(:v AS vector), c.id LIMIT :n")
            .param("v", RagRepository.vectorLiteral(vector)).param("n", limit)
            .query(Long.class).list();
    }

    /** FTS trên `content_tsv` (không dấu): khớp BẤT KỲ từ khoá nào, xếp theo ts_rank. Từ khoá chỉ gồm [a-z0-9]. */
    public List<Long> textSearch(List<String> keywords, int limit) {
        if (keywords.isEmpty()) return List.of();
        String query = String.join(" | ", keywords);
        return jdbc.sql("SELECT c.id FROM rag_chunk c, to_tsquery('simple', :q) q WHERE c.content_tsv @@ q AND"
                + VISIBLE_CHUNK + " ORDER BY ts_rank(c.content_tsv, q) DESC, c.id LIMIT :n")
            .param("q", query).param("n", limit)
            .query(Long.class).list();
    }

    /**
     * Bài GUIDE chứa nguyên một trong các cụm tên (FTS `a <-> b`), điểm cao trước. Dùng khi câu chỉ hỏi giá/giờ:
     * tìm theo từ lẻ ("ba | na") kéo cả bài lạc đề ("Mùa khô", "Mỹ Sơn" cho "Mỹ Khê" — review D14 vòng 9).
     */
    public List<Long> guidesMentioning(List<String> phrases, int limit) {
        if (phrases.isEmpty() || limit <= 0) return List.of();
        String query = String.join(" | ", phrases.stream().map(p -> "(" + p + ")").toList());
        return jdbc.sql("SELECT c.id FROM rag_chunk c, to_tsquery('simple', :q) q WHERE c.source_type = 'GUIDE'"
                + " AND c.content_tsv @@ q ORDER BY ts_rank(c.content_tsv, q) DESC, c.id LIMIT :n")
            .param("q", query).param("n", limit)
            .query(Long.class).list();
    }

    public List<ChunkRow> chunks(Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("SELECT id, place_id, source_type, content FROM rag_chunk WHERE id IN (:ids)")
            .param("ids", ids)
            .query((rs, i) -> new ChunkRow(rs.getLong("id"), (Long) rs.getObject("place_id"),
                rs.getString("source_type"), rs.getString("content")))
            .list();
    }

    /** Mọi khoảng giá (min, max) của các địa điểm — dùng cho hậu kiểm số tiền. */
    public List<Range> priceRanges(Collection<Long> placeIds) {
        if (placeIds.isEmpty()) return List.of();
        return jdbc.sql("SELECT min_vnd, max_vnd FROM place_price WHERE place_id IN (:ids)")
            .param("ids", placeIds)
            .query((rs, i) -> new Range(rs.getLong("min_vnd"), rs.getLong("max_vnd")))
            .list();
    }
}
