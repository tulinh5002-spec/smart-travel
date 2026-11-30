package vn.smarttravel.ai.service;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/** /ai/status với Ollama giả (JDK HttpServer): model có/thiếu, lỗi HTTP, treo, tắt, cache. */
class OllamaAiStatusTest {

    static final String TAGS = """
        {"models":[{"name":"bge-m3:latest","model":"bge-m3:latest"},
                   {"name":"qwen2.5:7b-instruct","model":"qwen2.5:7b-instruct"}]}""";

    HttpServer server;
    volatile int status = 200;
    volatile String body = TAGS;
    volatile long delayMs = 0;
    final AtomicInteger calls = new AtomicInteger();
    final AtomicLong clock = new AtomicLong();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/api/tags", ex -> {
            calls.incrementAndGet();
            try {
                if (delayMs > 0) Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, b.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(b);
            } catch (IOException ignored) {
                // client đã bỏ (hết giờ)
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    OllamaAiStatus status(String model) {
        return status(model, Duration.ofSeconds(2));
    }

    OllamaAiStatus status(String model, Duration timeout) {
        return new OllamaAiStatus("http://127.0.0.1:" + server.getAddress().getPort() + "/", model,
            timeout, Duration.ofSeconds(30), clock::get);
    }

    @Test
    void onlineWhenChatModelInstalled() {
        assertThat(status("qwen2.5:7b-instruct").online()).isTrue();
        assertThat(status("bge-m3").online()).as("thiếu tag = :latest").isTrue();
    }

    @Test
    void offlineWhenChatModelMissing() {
        assertThat(status("llama3:8b").online()).isFalse();
        body = "{\"models\":[]}";
        assertThat(status("qwen2.5:7b-instruct").online()).isFalse();
    }

    @Test
    void offlineOnHttpErrorOrBadJson() {
        status = 500;
        assertThat(status("qwen2.5:7b-instruct").online()).isFalse();
        status = 200;
        body = "không phải json";
        assertThat(status("qwen2.5:7b-instruct").online()).isFalse();
    }

    @Test
    void offlineWhenSlowWithinTimeout() {
        delayMs = 3000;
        long t0 = System.nanoTime();
        assertThat(status("qwen2.5:7b-instruct", Duration.ofMillis(500)).online()).isFalse();
        assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofMillis(2000));
    }

    @Test
    void slowWhileRecentlyOnlineStaysOnlineUntilGraceEnds() {
        var st = new OllamaAiStatus("http://127.0.0.1:" + server.getAddress().getPort(), "qwen2.5:7b-instruct",
            Duration.ofSeconds(1), Duration.ofSeconds(30), Duration.ofMinutes(5), clock::get);
        assertThat(st.online()).isTrue();
        delayMs = 3000; // Ollama đang sinh câu trả lời trên CPU: /api/tags chậm (hạn 1 s: lần gọi đầu của HttpClient nguội ~350 ms)
        clock.addAndGet(Duration.ofSeconds(31).toNanos());
        assertThat(st.online()).as("chậm, mới online 31 s trước").isTrue();
        clock.addAndGet(Duration.ofMinutes(5).toNanos());
        assertThat(st.online()).as("chậm quá 5 phút kể từ lần online cuối").isFalse();
        delayMs = 0;
        clock.addAndGet(Duration.ofSeconds(31).toNanos());
        assertThat(st.online()).isTrue();
        status = 500; // lỗi thật thì offline ngay, không chờ hết grace
        clock.addAndGet(Duration.ofSeconds(31).toNanos());
        assertThat(st.online()).isFalse();
    }

    @Test
    void slowWithoutEverBeingOnlineIsOffline() {
        delayMs = 3000;
        var st = new OllamaAiStatus("http://127.0.0.1:" + server.getAddress().getPort(), "qwen2.5:7b-instruct",
            Duration.ofSeconds(1), Duration.ofSeconds(30), Duration.ofMinutes(5), clock::get);
        assertThat(st.online()).isFalse();
    }

    @Test
    void offlineWhenNothingListens() throws IOException {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        var st = new OllamaAiStatus("http://127.0.0.1:" + port, "qwen2.5:7b-instruct",
            Duration.ofMillis(500), Duration.ofSeconds(30), clock::get);
        assertThat(st.online()).isFalse();
    }

    @Test
    void resultIsCachedForTtl() {
        OllamaAiStatus st = status("qwen2.5:7b-instruct");
        assertThat(st.online()).isTrue();
        status = 500;
        clock.addAndGet(Duration.ofSeconds(29).toNanos());
        assertThat(st.online()).as("còn trong cache").isTrue();
        assertThat(calls).hasValue(1);
        clock.addAndGet(Duration.ofSeconds(2).toNanos());
        assertThat(st.online()).as("hết cache → hỏi lại").isFalse();
        assertThat(calls).hasValue(2);
    }
}
