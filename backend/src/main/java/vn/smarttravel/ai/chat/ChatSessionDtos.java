package vn.smarttravel.ai.chat;

import vn.smarttravel.ai.chat.ChatDtos.Source;
import vn.smarttravel.ai.chat.ChatDtos.Warning;
import vn.smarttravel.place.dto.PlaceDtos.PlaceCard;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** DTO lịch sử chat (D15, docs/API.md): danh sách phiên, tin nhắn của phiên, đổi tên, lượt hỏi trong giờ. */
public final class ChatSessionDtos {

    private ChatSessionDtos() {}

    public static final int MAX_TITLE = 60;

    public record SessionSummary(UUID id, String title, OffsetDateTime updatedAt) {}

    /**
     * Tin nhắn: câu hỏi (USER) rồi câu trả lời mới nhất của nó (ASSISTANT). {@code warnings} đọc từ `meta` (như
     * `done.warnings`); {@code places} là đúng các thẻ đã gửi trong `done` (địa điểm đã ẩn thì bỏ).
     */
    public record MessageDto(long id, String role, String content, List<Source> sources, List<PlaceCard> places,
                             boolean suggestPlanner, List<Warning> warnings, OffsetDateTime createdAt) {}

    public record RenameRequest(String title) {}

    public record Quota(int used, int limit, OffsetDateTime resetAt) {}
}
