package vn.smarttravel.ai.service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;

/**
 * Online = Ollama trả lời `GET /api/tags` trong hạn và đã có model chat. Thiếu model embedding vẫn online
 * (chat chỉ dùng FTS). Kết quả cache {@code app.ai.status-ttl}; nhiều request cùng lúc chỉ gọi Ollama một lần.
 * Hết hạn chờ (Ollama đang sinh câu trả lời trên CPU nên trả `/api/tags` chậm — đã đo D14) mà lần online gần nhất
 * chưa quá {@code app.ai.status-busy-grace} thì vẫn coi là online; bị từ chối kết nối / lỗi HTTP thì offline ngay.
 */
@Component
@Profile("!ai-fake")
public class OllamaAiStatus implements AiStatus {

    private static final Logger log = LoggerFactory.getLogger(OllamaAiStatus.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final URI tagsUri;
    private final String chatModel;
    private final Duration timeout;
    private final long ttlNanos;
    private final long busyGraceNanos;
    private final HttpClient http;
    private final LongSupplier nanoTime;

    private boolean cached;
    private long checkedAt;
    private boolean everChecked;
    private long lastOnlineAt;
    private boolean everOnline;

    enum Check { ONLINE, OFFLINE, BUSY }

    @Autowired
    public OllamaAiStatus(@Value("${spring.ai.ollama.base-url:http://localhost:11434}") String baseUrl,
                          @Value("${spring.ai.ollama.chat.model:qwen2.5:7b-instruct}") String chatModel,
                          @Value("${app.ai.status-timeout:2s}") Duration timeout,
                          @Value("${app.ai.status-ttl:30s}") Duration ttl,
                          @Value("${app.ai.status-busy-grace:5m}") Duration busyGrace) {
        this(baseUrl, chatModel, timeout, ttl, busyGrace, System::nanoTime);
    }

    OllamaAiStatus(String baseUrl, String chatModel, Duration timeout, Duration ttl, LongSupplier nanoTime) {
        this(baseUrl, chatModel, timeout, ttl, Duration.ZERO, nanoTime);
    }

    OllamaAiStatus(String baseUrl, String chatModel, Duration timeout, Duration ttl, Duration busyGrace,
                   LongSupplier nanoTime) {
        this.tagsUri = URI.create(baseUrl.replaceAll("/+$", "") + "/api/tags");
        this.chatModel = chatModel;
        this.timeout = timeout;
        this.ttlNanos = ttl.toNanos();
        this.busyGraceNanos = busyGrace.toNanos();
        this.nanoTime = nanoTime;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public synchronized boolean online() {
        long now = nanoTime.getAsLong();
        if (everChecked && now - checkedAt < ttlNanos) return cached;
        Check c = check();
        boolean result = c == Check.ONLINE
            || (c == Check.BUSY && everOnline && now - lastOnlineAt < busyGraceNanos);
        if (c == Check.ONLINE) {
            lastOnlineAt = now;
            everOnline = true;
        }
        if (everChecked && result != cached) log.info("Ollama {}", result ? "online" : "offline");
        cached = result;
        checkedAt = nanoTime.getAsLong();
        everChecked = true;
        return result;
    }

    Check check() {
        HttpRequest req = HttpRequest.newBuilder(tagsUri).timeout(timeout).GET().build();
        var future = http.sendAsync(req, HttpResponse.BodyHandlers.ofString());
        try {
            // HttpRequest.timeout không tính thời gian đọc body: chặn cả lần gọi.
            HttpResponse<String> res = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (res.statusCode() != 200) return Check.OFFLINE;
            return hasModel(JSON.readTree(res.body()), chatModel) ? Check.ONLINE : Check.OFFLINE;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            return Check.OFFLINE;
        } catch (TimeoutException e) {
            future.cancel(true);
            log.debug("Ollama trả /api/tags chậm (đang bận?)");
            return Check.BUSY;
        } catch (Exception e) {
            future.cancel(true);
            // HttpRequest.timeout hết trước future.get: vẫn là "chậm"; hết hạn KẾT NỐI thì coi như tắt.
            Throwable cause = e.getCause();
            if (cause instanceof java.net.http.HttpTimeoutException
                && !(cause instanceof java.net.http.HttpConnectTimeoutException)) {
                log.debug("Ollama trả /api/tags chậm (đang bận?)");
                return Check.BUSY;
            }
            log.debug("Ollama không phản hồi: {}", e.toString());
            return Check.OFFLINE;
        }
    }

    /** `name` của Ollama có thể thiếu tag (`bge-m3` ↔ `bge-m3:latest`). */
    static boolean hasModel(JsonNode tags, String model) {
        String want = withTag(model);
        for (JsonNode m : tags.path("models")) {
            if (want.equals(withTag(m.path("name").asString(""))) || want.equals(withTag(m.path("model").asString("")))) {
                return true;
            }
        }
        return false;
    }

    private static String withTag(String name) {
        return name.contains(":") ? name : name + ":latest";
    }
}
