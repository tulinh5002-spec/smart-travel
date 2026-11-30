package vn.smarttravel.ai.chat;

import com.fasterxml.jackson.annotation.JsonInclude;
import vn.smarttravel.place.dto.PlaceDtos.PlaceCard;

import java.util.List;
import java.util.UUID;

/** Request và dữ liệu các event SSE của `POST /chat/messages` (docs/API.md, docs/TECH.md 7.3 bước 8). */
public final class ChatDtos {

    private ChatDtos() {}

    /** {@code message} kiểm ở service (sau NFC + strip); {@code regenerate} = trả lời lại câu hỏi cuối của phiên. */
    public record ChatRequest(UUID sessionId, String message, Boolean regenerate) {

        public boolean isRegenerate() {
            return Boolean.TRUE.equals(regenerate);
        }
    }

    /**
     * Một nguồn trích dẫn. {@code key}: `P{placeId}` (địa điểm) hoặc `G{chunkId}` (bài hướng dẫn).
     * {@code focus}: địa điểm câu hỏi nhắc tới (câu nối tiếp "còn giờ mở cửa?" dùng lại địa điểm này).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Source(String key, Long placeId, String slug, String name, Boolean focus) {}

    public record Meta(UUID sessionId, List<Source> sources) {}

    public record Token(String t) {}

    /** {@code code}: PRICE_MISMATCH; {@code text}: số tiền đúng như trong câu trả lời. */
    public record Warning(String code, String text) {}

    public record Done(long messageId, List<Warning> warnings, List<PlaceCard> places, boolean suggestPlanner) {}

    /** AI_UNAVAILABLE, AI_BUSY, AI_TIMEOUT, AI_ERROR. */
    public record Error(String code) {}
}
