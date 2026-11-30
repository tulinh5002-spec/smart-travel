package vn.smarttravel.ai.chat;

import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import vn.smarttravel.ai.chat.ChatDtos.ChatRequest;
import vn.smarttravel.ai.chat.ChatService.Prepared;
import vn.smarttravel.ai.service.AiStatus;
import vn.smarttravel.common.error.ApiException;
import vn.smarttravel.common.security.RateLimiter;
import vn.smarttravel.common.security.RateLimiter.Rule;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * `POST /chat/messages` (docs/API.md, công khai): trả SSE `meta → token* → done | error`. Lỗi request (400, 401,
 * 404, 429) trả HTTP thường trước khi mở stream; AI tắt → event `error{AI_UNAVAILABLE}` và không tính lượt.
 */
@RestController
@RequestMapping("/api/v1/chat")
public class ChatController {

    private final ChatService service;
    private final ChatRepository repo;
    private final AiStatus aiStatus;
    private final RateLimiter limiter;
    private final long emitterTimeoutMs;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    public ChatController(ChatService service, ChatRepository repo, AiStatus aiStatus, RateLimiter limiter,
                          @Value("${app.ai.chat.timeout:240s}") Duration timeout,
                          @Value("${app.ai.chat.queue-wait:10s}") Duration queueWait,
                          @Value("${app.ai.chat.embed-timeout:15s}") Duration embedTimeout) {
        this.service = service;
        this.repo = repo;
        this.aiStatus = aiStatus;
        this.limiter = limiter;
        // Hạn của cả kết nối > tổng các hạn bên trong (embed + chờ lượt + LLM) + 60 s cho DB/hậu kiểm: emitter
        // không bao giờ hết hạn trước pipeline, client luôn nhận `done` hoặc `error` (review D14).
        this.emitterTimeoutMs = embedTimeout.plus(queueWait).plus(timeout).plusSeconds(60).toMillis();
    }

    @PostMapping(value = "/messages", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter send(@RequestBody ChatRequest request, Authentication auth, HttpServletRequest http,
                           HttpServletResponse response) {
        Long userId = optionalUserId(auth);
        if (userId != null && !repo.userExists(userId)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Tài khoản không còn tồn tại");
        }
        Prepared prepared = service.prepare(request, userId);

        response.setHeader("Cache-Control", "no-cache, no-store");
        response.setHeader("X-Accel-Buffering", "no"); // nginx không gom buffer stream
        SseEmitter emitter = new SseEmitter(emitterTimeoutMs);
        if (!aiStatus.online()) {
            sendAndComplete(emitter, "error", new ChatDtos.Error("AI_UNAVAILABLE"));
            return emitter;
        }
        if (userId != null) {
            limiter.consume(Rule.CHAT_USER, String.valueOf(userId));
        } else {
            limiter.consume(Rule.CHAT_GUEST, http.getRemoteAddr());
        }
        workers.execute(() -> {
            try {
                service.run(prepared, new EmitterSink(emitter));
                emitter.complete();
            } catch (RuntimeException e) {
                emitter.completeWithError(e);
            }
        });
        return emitter;
    }

    /**
     * Ghi event vào emitter. Emitter đã đóng (client ngắt, hết hạn, lỗi mạng) thì báo IOException để pipeline dừng
     * và huỷ request tới Ollama, kể cả khi Spring ném IllegalStateException vì emitter đã hoàn tất.
     */
    static final class EmitterSink implements ChatService.Sink {

        private final SseEmitter emitter;
        private volatile boolean closed;

        EmitterSink(SseEmitter emitter) {
            this.emitter = emitter;
            emitter.onTimeout(() -> closed = true);
            emitter.onError(e -> closed = true);
            emitter.onCompletion(() -> closed = true);
        }

        @Override
        public void send(String event, Object data) throws IOException {
            write(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        }

        @Override
        public void ping() throws IOException {
            write(SseEmitter.event().comment("ping"));
        }

        private void write(SseEmitter.SseEventBuilder builder) throws IOException {
            if (closed) throw new IOException("SSE đã đóng");
            try {
                emitter.send(builder);
            } catch (IllegalStateException e) {
                closed = true;
                throw new IOException("SSE đã đóng", e);
            } catch (IOException e) {
                closed = true;
                throw e;
            }
        }
    }

    private static void sendAndComplete(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
            emitter.complete();
        } catch (IOException e) {
            emitter.completeWithError(e);
        }
    }

    private static Long optionalUserId(Authentication auth) {
        if (!(auth instanceof JwtAuthenticationToken)) return null;
        try {
            return Long.parseLong(auth.getName());
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Token không hợp lệ");
        }
    }

    @PreDestroy
    void shutdown() {
        workers.shutdownNow();
    }
}
