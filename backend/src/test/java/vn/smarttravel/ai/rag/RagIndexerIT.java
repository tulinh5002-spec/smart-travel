package vn.smarttravel.ai.rag;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;
import vn.smarttravel.ai.fake.FakeAiConfig.FakeEmbeddingModel;
import vn.smarttravel.place.seed.SeedService;
import vn.smarttravel.review.service.ReviewService;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Index RAG trên seed thật với profile ai-fake (embedding băm, không cần Ollama). */
@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
@AutoConfigureMockMvc
class RagIndexerIT {

    @Autowired RagIndexer indexer;
    @Autowired RagRepository repo;
    @Autowired SeedService seed;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired ReviewService reviews;
    @Autowired EmbeddingModel embeddingModel;

    @BeforeEach
    void load() throws Exception {
        indexer.awaitIdle();
        jdbc.sql("DELETE FROM rag_chunk").update();
        seed.load();
    }

    @AfterEach
    void cleanUp() throws Exception {
        indexer.awaitIdle();
        jdbc.sql("DELETE FROM rag_chunk").update();
        jdbc.sql("DELETE FROM place").update();
        jdbc.sql("DELETE FROM area").update();
        jdbc.sql("DELETE FROM tag").update();
        jdbc.sql("DELETE FROM app_user WHERE email LIKE 'rag-%'").update();
    }

    long count(String where) {
        return jdbc.sql("SELECT count(*) FROM rag_chunk WHERE " + where).query(Long.class).single();
    }

    long placeId(String slug) {
        return jdbc.sql("SELECT id FROM place WHERE slug = :s").param("s", slug).query(Long.class).single();
    }

    long user(String name) {
        return jdbc.sql("INSERT INTO app_user (email, password_hash, display_name) VALUES (:e, 'x', :n) RETURNING id")
            .param("e", "rag-" + name + "@test.local").param("n", name).query(Long.class).single();
    }

    boolean embeddingEquals(String key, String content) {
        return jdbc.sql("SELECT embedding = CAST(:v AS vector) FROM rag_chunk WHERE source_key = :k")
            .param("v", RagRepository.vectorLiteral(FakeEmbeddingModel.vector(content)))
            .param("k", key).query(Boolean.class).single();
    }

    @Test
    void indexesEveryPublishedPlaceAndGuideWithEmbeddings() {
        indexer.reindexAll();

        long published = jdbc.sql("SELECT count(*) FROM place WHERE status = 'PUBLISHED'").query(Long.class).single();
        assertThat(published).isPositive();
        assertThat(jdbc.sql("SELECT count(DISTINCT place_id) FROM rag_chunk WHERE source_type = 'PLACE'")
            .query(Long.class).single()).isEqualTo(published);
        assertThat(count("source_type = 'GUIDE'")).isEqualTo(RagIndexer.loadGuides().size()).isPositive();
        assertThat(count("source_type = 'REVIEWS'")).as("seed chưa có review").isZero();
        assertThat(count("embedding IS NULL")).isZero();
        assertThat(jdbc.sql("SELECT DISTINCT vector_dims(embedding) FROM rag_chunk").query(Integer.class).list())
            .containsExactly(RagIndexer.DIMENSIONS);
        assertThat(repo.counts()).isEqualTo(new RagRepository.Counts(count("true"), 0));

        // Chunk PLACE có đủ thông tin từ DB (giá, giờ, khu vực) và vector khớp nội dung.
        long baNa = placeId("ba-na-hills");
        String content = jdbc.sql("SELECT content FROM rag_chunk WHERE source_key = :k")
            .param("k", "PLACE:" + baNa + ":1").query(String.class).single();
        assertThat(content).startsWith("Bà Nà Hills — điểm tham quan — khu ").contains("Giờ mở cửa: ")
            .contains(" đ/người lớn").contains(" (khảo sát ");
        assertThat(embeddingEquals("PLACE:" + baNa + ":1", content)).isTrue();

        // Tìm theo vector (cosine) ra đúng chunk. Embedding giả là túi từ, không có ngữ nghĩa, nên hỏi bằng
        // chính nội dung chunk (khoảng cách 0).
        String nearest = jdbc.sql("SELECT source_key FROM rag_chunk ORDER BY embedding <=> CAST(:v AS vector) LIMIT 1")
            .param("v", RagRepository.vectorLiteral(embeddingModel.embed(content)))
            .query(String.class).single();
        assertThat(nearest).isEqualTo("PLACE:" + baNa + ":1");
    }

    @Test
    void secondSyncWritesNothingAndKeepsVectors() {
        indexer.reindexAll();
        long total = count("true");
        RagIndexer.SyncResult again = indexer.syncAll();
        assertThat(again).isEqualTo(new RagIndexer.SyncResult((int) total, 0, 0));
        assertThat(count("embedding IS NULL")).isZero();
        assertThat(indexer.embedPending()).isEqualTo(new RagIndexer.EmbedResult(0, false));
    }

    @Test
    void changedPlaceIsReembeddedAndUnpublishedPlaceRemoved() {
        indexer.reindexAll();
        long baNa = placeId("ba-na-hills");
        long other = placeId("cau-rong");
        jdbc.sql("UPDATE place SET description = 'Mô tả mới hoàn toàn' WHERE id = :id").param("id", baNa).update();
        jdbc.sql("UPDATE place SET status = 'DRAFT' WHERE id = :id").param("id", other).update();

        RagIndexer.SyncResult s = indexer.syncAll();
        assertThat(s.written()).isEqualTo(1);
        assertThat(s.deleted()).isEqualTo(1);
        assertThat(count("embedding IS NULL")).isEqualTo(1);
        assertThat(count("place_id = " + other)).isZero();

        assertThat(indexer.embedPending()).isEqualTo(new RagIndexer.EmbedResult(1, false));
        String key = "PLACE:" + baNa + ":1";
        String content = jdbc.sql("SELECT content FROM rag_chunk WHERE source_key = :k").param("k", key)
            .query(String.class).single();
        assertThat(content).endsWith("\nMô tả mới hoàn toàn");
        assertThat(embeddingEquals(key, content)).isTrue();

        // Đăng lại: syncPlace thêm chunk trở lại.
        jdbc.sql("UPDATE place SET status = 'PUBLISHED' WHERE id = :id").param("id", other).update();
        indexer.reindexPlace(other);
        assertThat(count("place_id = " + other + " AND embedding IS NOT NULL")).isEqualTo(1);
    }

    String content(String key) {
        return jdbc.sql("SELECT content FROM rag_chunk WHERE source_key = :k").param("k", key)
            .query(String.class).single();
    }

    private void await() {
        try {
            indexer.awaitIdle();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void reviewChangesReindexPlaceAfterCommit() throws Exception {
        indexer.reindexAll();
        long baNa = placeId("ba-na-hills");
        long alice = user("alice");
        long bob = user("bob");
        String key = "REVIEWS:" + baNa;

        // Chỉ chạy sau commit: trong transaction, chờ việc nền xong mà chưa có chunk. Nếu listener chạy trước
        // commit thì việc nền không thấy review chưa commit và sau commit không còn ai index lại.
        var created = tx.execute(st -> {
            var r = reviews.create(baNa, alice, 4, "Cáp treo dài, cảnh rất đẹp, nên đi sớm");
            await();
            assertThat(count("source_key = '" + key + "'")).as("chưa commit thì chưa index").isZero();
            return r;
        });
        indexer.awaitIdle();
        String content = content(key);
        assertThat(content).isEqualTo("Đánh giá của du khách về Bà Nà Hills: điểm trung bình 4,0/5 từ 1 đánh giá.\n"
            + "- (4/5) Cáp treo dài, cảnh rất đẹp, nên đi sớm");
        assertThat(embeddingEquals(key, content)).isTrue();

        // Sửa → chunk đổi theo, embed lại.
        reviews.update(created.id(), alice, 2, "Đông quá, xếp hàng cáp treo rất lâu");
        indexer.awaitIdle();
        content = content(key);
        assertThat(content).contains("điểm trung bình 2,0/5").endsWith("- (2/5) Đông quá, xếp hàng cáp treo rất lâu");
        assertThat(embeddingEquals(key, content)).isTrue();

        // Bị báo cáo một lần → không còn dùng cho RAG → chunk REVIEWS bị xoá.
        reviews.report(created.id(), bob, "spam");
        indexer.awaitIdle();
        assertThat(count("source_key = '" + key + "'")).isZero();
        assertThat(count("place_id = " + baNa)).as("chunk PLACE vẫn còn").isEqualTo(1);

        // Xoá review hợp lệ duy nhất → hết chunk.
        var second = reviews.create(baNa, bob, 5, "Cầu Vàng rất đẹp vào buổi sáng");
        indexer.awaitIdle();
        assertThat(content(key)).endsWith("- (5/5) Cầu Vàng rất đẹp vào buổi sáng");
        reviews.delete(second.id(), bob);
        indexer.awaitIdle();
        assertThat(count("source_key = '" + key + "'")).isZero();
    }

    @Test
    void rolledBackReviewDoesNotTriggerIndex() throws Exception {
        indexer.reindexAll();
        long baNa = placeId("ba-na-hills");
        long alice = user("carol");
        // Làm lệch hash chunk PLACE: nếu việc index địa điểm có chạy thì nó sẽ ghi lại chunk này.
        String key = "PLACE:" + baNa + ":1";
        jdbc.sql("UPDATE rag_chunk SET content_hash = 'lech' WHERE source_key = :k").param("k", key).update();
        tx.executeWithoutResult(st -> {
            reviews.create(baNa, alice, 5, "Nội dung sẽ bị huỷ cùng transaction");
            st.setRollbackOnly();
        });
        indexer.awaitIdle();
        assertThat(count("source_type = 'REVIEWS'")).isZero();
        assertThat(jdbc.sql("SELECT content_hash FROM rag_chunk WHERE source_key = :k").param("k", key)
            .query(String.class).single()).as("rollback không kích hoạt index").isEqualTo("lech");
    }

    @Test
    void upsertSkipsChunkOfDeletedPlace() {
        long missing = jdbc.sql("SELECT coalesce(max(id), 0) + 1000 FROM place").query(Long.class).single();
        assertThat(repo.upsert(new RagChunk("PLACE", "PLACE:" + missing + ":1", missing, "x"))).isFalse();
        assertThat(count("source_key = 'PLACE:" + missing + ":1'")).isZero();
        assertThat(repo.upsert(new RagChunk("GUIDE", "GUIDE:thu#1", null, "y"))).as("GUIDE không cần địa điểm")
            .isTrue();
    }

    @Test
    void embeddingFailureKeepsNullAndNextRunRetries() {
        AtomicInteger calls = new AtomicInteger();
        RagIndexer down = new RagIndexer(repo, failing(calls, null), tx, 4, false);
        down.syncAll();
        long total = count("true");
        assertThat(down.embedPending()).isEqualTo(new RagIndexer.EmbedResult(0, true));
        assertThat(calls).as("dừng ngay ở lô đầu").hasValue(1);
        assertThat(count("embedding IS NULL")).isEqualTo(total);

        RagIndexer wrongDims = new RagIndexer(repo, failing(calls, new float[768]), tx, 4, false);
        assertThat(wrongDims.embedPending()).isEqualTo(new RagIndexer.EmbedResult(0, true));
        assertThat(count("embedding IS NULL")).isEqualTo(total);

        assertThat(indexer.embedPending()).isEqualTo(new RagIndexer.EmbedResult((int) total, false));
        assertThat(count("embedding IS NULL")).isZero();
    }

    /** {@code vector == null}: luôn ném lỗi như Ollama tắt; ngược lại trả vector sai số chiều. */
    static EmbeddingModel failing(AtomicInteger calls, float[] vector) {
        return new EmbeddingModel() {
            @Override
            public EmbeddingResponse call(EmbeddingRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<float[]> embed(List<String> texts) {
                calls.incrementAndGet();
                if (vector == null) throw new IllegalStateException("Connection refused");
                List<float[]> out = new ArrayList<>();
                texts.forEach(t -> out.add(vector));
                return out;
            }

            @Override
            public float[] embed(Document document) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
