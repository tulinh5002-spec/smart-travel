package vn.smarttravel.ai.rag;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import vn.smarttravel.ai.rag.RagRepository.Pending;
import vn.smarttravel.ai.rag.RagRepository.ReviewSource;
import vn.smarttravel.review.service.ReviewsChangedEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Đồng bộ `rag_chunk` với dữ liệu (docs/TECH.md 7.2) rồi embed các chunk chưa có vector.
 * Khởi động: chạy nền toàn bộ (tắt bằng {@code app.ai.index-on-startup=false}). Review đổi: chạy nền lại
 * chunk của địa điểm đó sau commit. Mọi lần chạy nối tiếp nhau (một luồng + khoá). Ollama lỗi thì để
 * `embedding = null`, lần chạy sau thử lại.
 */
@Service
public class RagIndexer {

    /** Số chiều của bge-m3, khớp cột `vector(1024)`. */
    public static final int DIMENSIONS = 1024;
    static final String GUIDE_PATTERN = "classpath*:seed/guides/*.md";

    private static final Logger log = LoggerFactory.getLogger(RagIndexer.class);

    private final RagRepository repo;
    private final EmbeddingModel embedding;
    private final TransactionTemplate tx;
    private final int batchSize;
    private final boolean indexOnStartup;
    private final ReentrantLock lock = new ReentrantLock();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "rag-indexer");
        t.setDaemon(true);
        return t;
    });

    public RagIndexer(RagRepository repo, EmbeddingModel embedding, TransactionTemplate tx,
                      @Value("${app.ai.embed-batch-size:16}") int batchSize,
                      @Value("${app.ai.index-on-startup:true}") boolean indexOnStartup) {
        this.repo = repo;
        this.embedding = embedding;
        this.tx = tx;
        this.batchSize = batchSize;
        this.indexOnStartup = indexOnStartup;
    }

    public record SyncResult(int chunks, int written, int deleted) {}

    public record EmbedResult(int embedded, boolean failed) {}

    // ---------- kích hoạt ----------

    @EventListener(ApplicationReadyEvent.class)
    void onReady() {
        if (indexOnStartup) submitReindexAll();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onReviewsChanged(ReviewsChangedEvent e) {
        submit(() -> reindexPlace(e.placeId()));
    }

    public Future<?> submitReindexAll() {
        return submit(this::reindexAll);
    }

    private Future<?> submit(Runnable job) {
        return executor.submit(() -> {
            try {
                job.run();
            } catch (RuntimeException ex) {
                log.error("RAG index lỗi", ex);
            }
        });
    }

    /**
     * Chờ các việc nền đã xếp hàng chạy xong. Chỉ dùng trong test: dọn dữ liệu (xoá place) trong lúc việc index
     * đang ghi `rag_chunk` có thể deadlock.
     */
    public void awaitIdle() throws Exception {
        executor.submit(() -> {}).get(30, TimeUnit.SECONDS);
    }

    @PreDestroy
    void stopExecutor() {
        executor.shutdownNow();
    }

    // ---------- việc ----------

    public void reindexAll() {
        SyncResult s = syncAll();
        EmbedResult e = embedPending();
        RagRepository.Counts c = repo.counts();
        log.info("RAG index: {} chunk (ghi {}, xoá {}), embed {}, còn chờ {}{}", s.chunks(), s.written(), s.deleted(),
            e.embedded(), c.pending(), e.failed() ? " (Ollama lỗi, sẽ thử lại lần sau)" : "");
    }

    public void reindexPlace(long placeId) {
        SyncResult s = syncPlace(placeId);
        if (s.written() > 0 || s.deleted() > 0) embedPending();
    }

    /** Đồng bộ toàn bộ: thêm/cập nhật chunk cần có, xoá chunk thừa (địa điểm ẩn/xoá, bài guide bỏ). */
    public SyncResult syncAll() {
        lock.lock();
        try {
            List<RagChunk> chunks = new ArrayList<>();
            repo.publishedPlaces(null).forEach(p -> chunks.addAll(ChunkBuilder.placeChunks(p)));
            for (ReviewSource r : repo.reviewSources(null)) chunks.addAll(reviewChunk(r));
            chunks.addAll(loadGuides());
            return tx.execute(st -> write(chunks, () -> repo.deleteAllExcept(keys(chunks))));
        } finally {
            lock.unlock();
        }
    }

    /** Đồng bộ chunk PLACE + REVIEWS của một địa điểm (không còn PUBLISHED thì xoá hết). */
    public SyncResult syncPlace(long placeId) {
        lock.lock();
        try {
            List<RagChunk> chunks = new ArrayList<>();
            repo.publishedPlaces(placeId).forEach(p -> chunks.addAll(ChunkBuilder.placeChunks(p)));
            if (!chunks.isEmpty()) {
                for (ReviewSource r : repo.reviewSources(placeId)) chunks.addAll(reviewChunk(r));
            }
            return tx.execute(st -> write(chunks, () -> repo.deletePlaceExcept(placeId, keys(chunks))));
        } finally {
            lock.unlock();
        }
    }

    /** Embed theo lô các chunk chưa có vector. Lỗi (Ollama tắt, sai số chiều…) thì dừng, giữ null. */
    public EmbedResult embedPending() {
        lock.lock();
        try {
            int done = 0;
            while (true) {
                List<Pending> batch = repo.pending(batchSize);
                if (batch.isEmpty()) return new EmbedResult(done, false);
                List<float[]> vectors;
                try {
                    vectors = embedding.embed(batch.stream().map(Pending::content).toList());
                    if (vectors.size() != batch.size()) {
                        throw new IllegalStateException("Số vector " + vectors.size() + " ≠ số chunk " + batch.size());
                    }
                    for (float[] v : vectors) {
                        if (v.length != DIMENSIONS) {
                            throw new IllegalStateException("Vector " + v.length + " chiều, cần " + DIMENSIONS);
                        }
                    }
                } catch (RuntimeException ex) {
                    log.warn("Embed lỗi, giữ embedding = null: {}", ex.toString());
                    return new EmbedResult(done, true);
                }
                int written = 0;
                for (int i = 0; i < batch.size(); i++) {
                    Pending p = batch.get(i);
                    if (repo.setEmbedding(p.id(), p.contentHash(), vectors.get(i))) written++;
                }
                done += written;
                // Không ghi được dòng nào (nội dung vừa đổi giữa chừng…) thì dừng, tránh lặp vô hạn.
                if (written == 0) return new EmbedResult(done, false);
            }
        } finally {
            lock.unlock();
        }
    }

    // ---------- phụ ----------

    private SyncResult write(List<RagChunk> chunks, java.util.function.IntSupplier deleteStale) {
        int written = 0;
        for (RagChunk c : chunks) if (repo.upsert(c)) written++;
        return new SyncResult(chunks.size(), written, deleteStale.getAsInt());
    }

    private static List<RagChunk> reviewChunk(ReviewSource r) {
        return ChunkBuilder.reviewsChunk(r.placeId(), r.placeName(), r.avgRating(), r.reviewCount(), r.recent());
    }

    private static Set<String> keys(List<RagChunk> chunks) {
        Set<String> keys = new LinkedHashSet<>();
        for (RagChunk c : chunks) {
            if (!keys.add(c.sourceKey())) throw new IllegalStateException("Trùng source_key " + c.sourceKey());
        }
        return keys;
    }

    static List<RagChunk> loadGuides() {
        Resource[] files;
        try {
            files = new PathMatchingResourcePatternResolver().getResources(GUIDE_PATTERN);
        } catch (IOException e) {
            log.warn("Không liệt kê được seed/guides, bỏ qua guide: {}", e.toString());
            return List.of();
        }
        return loadGuides(files);
    }

    /** Bài lỗi (đọc hỏng, sai định dạng) chỉ bị bỏ qua kèm WARN, không làm hỏng cả lượt index. */
    static List<RagChunk> loadGuides(Resource[] files) {
        Resource[] sorted = files.clone();
        Arrays.sort(sorted, Comparator.comparing(Resource::getFilename));
        List<RagChunk> out = new ArrayList<>();
        for (Resource f : sorted) {
            String name = f.getFilename();
            try {
                String md = f.getContentAsString(StandardCharsets.UTF_8);
                out.addAll(ChunkBuilder.guideChunks(name.substring(0, name.length() - 3), md));
            } catch (IOException | RuntimeException e) {
                log.warn("Bỏ qua bài guide {}: {}", name, e.toString());
            }
        }
        return out;
    }
}
