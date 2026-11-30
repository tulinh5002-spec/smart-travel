package vn.smarttravel.ai.chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.smarttravel.ai.chat.ChatDtos.Source;
import vn.smarttravel.ai.chat.ChatDtos.Warning;
import vn.smarttravel.ai.chat.ChatRepository.SessionRow;
import vn.smarttravel.ai.chat.ChatRepository.TurnRow;
import vn.smarttravel.ai.chat.ChatSessionDtos.MessageDto;
import vn.smarttravel.ai.chat.ChatSessionDtos.Quota;
import vn.smarttravel.ai.chat.ChatSessionDtos.SessionSummary;
import vn.smarttravel.common.error.ApiException;
import vn.smarttravel.common.security.RateLimiter;
import vn.smarttravel.common.security.RateLimiter.Rule;
import vn.smarttravel.place.dto.PlaceDtos.PlaceCard;
import vn.smarttravel.place.repo.PlaceRepository;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Lịch sử chat (D15): danh sách phiên, đọc / đổi tên / xoá phiên, lượt hỏi trong giờ. Quyền giống
 * `POST /chat/messages` (ChatService.prepare): phiên của khách ai có id cũng dùng được, phiên của user chỉ chủ phiên;
 * không phải chủ hoặc không tồn tại → 404 (không lộ phiên có tồn tại hay không).
 */
@Service
public class ChatSessionService {

    private static final Logger log = LoggerFactory.getLogger(ChatSessionService.class);

    /** Số phiên tối đa trả về ở `GET /chat/sessions`; số câu hỏi gần nhất trả về ở `GET …/messages`. */
    static final int MAX_SESSIONS = 100;
    static final int MAX_TURNS = 200;

    private static final TypeReference<List<Source>> SOURCES = new TypeReference<>() {};

    private final ChatRepository repo;
    private final PlaceRepository places;
    private final RateLimiter limiter;
    private final JsonMapper json;
    private final Clock clock;

    public ChatSessionService(ChatRepository repo, PlaceRepository places, RateLimiter limiter, JsonMapper json,
                              Clock clock) {
        this.repo = repo;
        this.places = places;
        this.limiter = limiter;
        this.json = json;
        this.clock = clock;
    }

    public List<SessionSummary> list(long userId) {
        return repo.sessionsOf(userId, MAX_SESSIONS).stream()
            .map(r -> new SessionSummary(r.id(), r.title(), r.updatedAt())).toList();
    }

    @Transactional(readOnly = true)
    public List<MessageDto> messages(UUID sessionId, Long userId) {
        owned(sessionId, userId);
        List<TurnRow> turns = repo.turns(sessionId, MAX_TURNS);

        // Đọc nguồn + meta của từng câu trả lời, gom id thẻ để tra một lần
        record Answer(List<Source> sources, List<Long> cardIds, boolean suggestPlanner, List<Warning> warnings) {}
        List<Answer> answers = new ArrayList<>(turns.size());
        Set<Long> allCards = new LinkedHashSet<>();
        for (TurnRow t : turns) {
            if (t.aId() == null) {
                answers.add(null);
                continue;
            }
            List<Source> sources = readSources(t.aSourcesJson());
            JsonNode meta = readTree(t.aMetaJson());
            List<Long> cardIds = cardIds(meta, sources);
            allCards.addAll(cardIds);
            answers.add(new Answer(sources, cardIds, meta.path("suggestPlanner").asBoolean(false), warnings(meta)));
        }
        Map<Long, PlaceCard> cards = places.findCardsByIds(allCards).stream()
            .collect(Collectors.toMap(PlaceCard::id, Function.identity()));

        List<MessageDto> out = new ArrayList<>(turns.size() * 2);
        for (int i = 0; i < turns.size(); i++) {
            TurnRow t = turns.get(i);
            out.add(new MessageDto(t.qId(), "USER", t.qContent(), List.of(), List.of(), false, List.of(),
                t.qCreatedAt()));
            Answer a = answers.get(i);
            if (a == null) continue;
            List<PlaceCard> placeCards = a.cardIds().stream().map(cards::get).filter(Objects::nonNull).toList();
            out.add(new MessageDto(t.aId(), "ASSISTANT", t.aContent(), a.sources(), placeCards, a.suggestPlanner(),
                a.warnings(), t.aCreatedAt()));
        }
        return out;
    }

    @Transactional
    public void rename(UUID sessionId, Long userId, String rawTitle) {
        String title = cleanTitle(rawTitle);
        owned(sessionId, userId);
        repo.renameSession(sessionId, title);
    }

    @Transactional
    public void delete(UUID sessionId, Long userId) {
        owned(sessionId, userId);
        repo.deleteSession(sessionId);
    }

    @Transactional
    public void deleteAll(long userId) {
        repo.deleteSessionsOf(userId);
    }

    /** Lượt hỏi trong giờ: cùng bộ đếm với rate limit của `POST /chat/messages` (user theo id, khách theo IP). */
    public Quota quota(Long userId, String remoteAddr) {
        RateLimiter.Usage u = userId != null
            ? limiter.usage(Rule.CHAT_USER, String.valueOf(userId))
            : limiter.usage(Rule.CHAT_GUEST, remoteAddr);
        OffsetDateTime now = OffsetDateTime.now(clock);
        return new Quota(u.used(), u.limit(), u.used() == 0 ? null : now.plus(u.resetIn()));
    }

    // ---------- tiện ích ----------

    private void owned(UUID sessionId, Long userId) {
        SessionRow s = repo.session(sessionId)
            .filter(r -> r.userId() == null || r.userId().equals(userId))
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy phiên chat"));
        Objects.requireNonNull(s);
    }

    /** Thẻ đã gửi trong `done` (meta.places, từ D15); bản ghi cũ không có thì lấy ≤ 3 địa điểm đầu của nguồn. */
    private static List<Long> cardIds(JsonNode meta, List<Source> sources) {
        JsonNode stored = meta.get("places");
        if (stored != null && stored.isArray()) {
            List<Long> ids = new ArrayList<>();
            for (JsonNode n : stored) if (n.canConvertToLong()) ids.add(n.asLong());
            return ids;
        }
        return sources.stream().map(Source::placeId).filter(Objects::nonNull).distinct()
            .limit(ChatService.PLACES_IN_DONE).toList();
    }

    private static List<Warning> warnings(JsonNode meta) {
        List<Warning> out = new ArrayList<>();
        for (JsonNode w : meta.path("warnings")) {
            String code = w.path("code").asString(null);
            if (code != null) out.add(new Warning(code, w.path("text").asString(null)));
        }
        return out;
    }

    private List<Source> readSources(String raw) {
        try {
            return raw == null ? List.of() : json.readValue(raw, SOURCES);
        } catch (RuntimeException e) {
            log.warn("Không đọc được sources của tin chat: {}", e.toString());
            return List.of();
        }
    }

    private JsonNode readTree(String raw) {
        try {
            return json.readTree(raw == null ? "{}" : raw);
        } catch (RuntimeException e) {
            log.warn("Không đọc được meta của tin chat: {}", e.toString());
            return json.createObjectNode();
        }
    }

    /**
     * Tên phiên 1..60 ký tự (code point) sau khi bỏ khoảng trắng hai đầu; chặn ký tự điều khiển, U+2028/2029 và ký tự
     * định dạng (bidi, BOM…) trừ ZWNJ/ZWJ và ký tự tag của emoji — cùng quy tắc tên lộ trình (D12).
     */
    static String cleanTitle(String raw) {
        String title = raw == null ? "" : raw.strip();
        if (title.isEmpty()) throw ApiException.invalidField("title", "Nhập tên cuộc trò chuyện");
        if (title.codePointCount(0, title.length()) > ChatSessionDtos.MAX_TITLE) {
            throw ApiException.invalidField("title", "Tên tối đa " + ChatSessionDtos.MAX_TITLE + " ký tự");
        }
        if (title.codePoints().anyMatch(ChatSessionService::forbidden)) {
            throw ApiException.invalidField("title", "Tên cuộc trò chuyện không hợp lệ");
        }
        return title;
    }

    private static boolean forbidden(int c) {
        if (Character.isISOControl(c)) return true;
        int type = Character.getType(c);
        if (type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR) return true;
        if (type != Character.FORMAT) return false;
        return !(c == 0x200C || c == 0x200D || (c >= 0xE0020 && c <= 0xE007F));
    }
}
