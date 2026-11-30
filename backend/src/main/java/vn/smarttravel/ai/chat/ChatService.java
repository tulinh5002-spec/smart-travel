package vn.smarttravel.ai.chat;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.Exceptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import vn.smarttravel.ai.chat.ChatDtos.ChatRequest;
import vn.smarttravel.ai.chat.ChatDtos.Done;
import vn.smarttravel.ai.chat.ChatDtos.Meta;
import vn.smarttravel.ai.chat.ChatDtos.Source;
import vn.smarttravel.ai.chat.ChatDtos.Token;
import vn.smarttravel.ai.chat.ChatDtos.Warning;
import vn.smarttravel.ai.chat.ChatRepository.ChunkRow;
import vn.smarttravel.ai.chat.ChatRepository.MessageRow;
import vn.smarttravel.ai.chat.ChatRepository.SessionRow;
import vn.smarttravel.ai.chat.ChatText.Intent;
import vn.smarttravel.ai.chat.PromptBuilder.Block;
import vn.smarttravel.ai.chat.PromptBuilder.Limits;
import vn.smarttravel.ai.chat.PromptBuilder.Turn;
import vn.smarttravel.ai.rag.ChunkBuilder;
import vn.smarttravel.ai.rag.ChunkBuilder.PlaceDoc;
import vn.smarttravel.ai.rag.RagRepository;
import vn.smarttravel.common.error.ApiException;
import vn.smarttravel.place.dto.PlaceDtos.PlaceCard;
import vn.smarttravel.place.repo.PlaceRepository;
import vn.smarttravel.weather.dto.WeatherDtos.DayForecast;
import vn.smarttravel.weather.service.WeatherService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Pipeline chat (docs/TECH.md 7.3): intent → entity → DỮ KIỆN → truy hồi (vector + FTS, RRF) → prompt → stream →
 * hậu kiểm số tiền → lưu. {@link #prepare} chạy trong luồng request (lỗi 400/404 trả HTTP thường);
 * {@link #run} chạy ở luồng riêng và chỉ báo lỗi qua event SSE `error`.
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    public static final int MAX_MESSAGE_CHARS = 500;
    /** Chuỗi thô dài quá mức này bị từ chối trước khi chuẩn hoá (tránh NFC trên chuỗi khổng lồ). */
    static final int MAX_RAW_CHARS = 2000;
    static final int RRF_K = 60;
    static final int RETRIEVE_EACH = 20;
    static final int ENTITY_LIMIT = 3;
    static final int RECOMMEND_LIMIT = 5;
    static final int PLACES_IN_DONE = 3;
    static final int DESCRIPTION_CHARS = 200;
    /** Intent mà DỮ KIỆN của địa điểm trả lời đủ. */
    static final Set<Intent> FACT_INTENTS = java.util.EnumSet.of(Intent.PRICE, Intent.HOURS);
    /**
     * Có lấy lại địa điểm của lượt trước không. Không lấy: câu lịch trình, hoặc gợi ý có danh sách theo loại/khu vực
     * ("Quán cà phê ở Sơn Trà giá bao nhiêu?"; danh sách không lọc theo khoảng cách nên "quán gần đó" cũng không giữ).
     * Câu thời tiết chỉ lấy khi có hỏi giá/giờ ("Nếu trời mưa thì có mở cửa không?" cần giờ của địa điểm đó;
     * "Nhiệt độ về đêm bao nhiêu?" thì không). Còn lại thì lấy — review D14 vòng 4–7.
     */
    static boolean inheritsFocus(Set<Intent> intents, boolean recommendList) {
        if (intents.contains(Intent.ITINERARY) || recommendList) return false;
        if (intents.contains(Intent.WEATHER)) return intents.contains(Intent.HOURS) || intents.contains(Intent.PRICE);
        return true;
    }

    /**
     * Ký tự điều khiển (trừ xuống dòng, tab), ngắt dòng U+2028/2029, ký tự đảo chiều bidi (U+200E/200F, U+061C,
     * U+202A–202E, U+2066–2069) và BOM — cùng quy tắc với tên lộ trình (D12). ZWJ/ZWNJ (emoji ghép) được phép.
     */
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}&&[^\\n\\t]]"
        + "|[\\u2028\\u2029\\u200E\\u200F\\u061C\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]");
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DM = DateTimeFormatter.ofPattern("dd/MM");
    private static final String[] DOW =
        {"", "thứ Hai", "thứ Ba", "thứ Tư", "thứ Năm", "thứ Sáu", "thứ Bảy", "Chủ nhật"};
    private static final Map<String, String> CATEGORY = Map.of(
        "ATTRACTION", "điểm tham quan", "FOOD", "quán ăn", "CAFE", "quán cà phê",
        "HOTEL", "khách sạn", "ACTIVITY", "hoạt động", "SHOPPING", "mua sắm");

    /** Kết quả kiểm tra request: đủ để chạy pipeline mà không cần đọc lại request. */
    /** {@code questionId}: id tin USER được trả lời lại khi "tạo lại"; null = câu hỏi mới (lưu ở {@link #run}). */
    public record Prepared(UUID sessionId, boolean newSession, Long userId, String question, boolean regenerate,
                           Long questionId, List<MessageRow> history) {}

    /** Nơi nhận event SSE. {@code send}/{@code ping} ném IOException khi client đã ngắt. */
    public interface Sink {
        void send(String event, Object data) throws IOException;

        /** Comment SSE giữ kết nối: ghi được thì client còn, lỗi thì đã ngắt (Tomcat chỉ biết khi ghi). */
        void ping() throws IOException;
    }

    private final ChatRepository repo;
    private final RagRepository rag;
    private final PlaceRepository places;
    private final ChatModel chatModel;
    private final EmbeddingModel embedding;
    private final WeatherService weather;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private final Clock clock;
    private final String systemPrompt;
    private final Semaphore slots;
    private final Duration queueWait;
    private final Duration embedTimeout;
    private final Duration heartbeat;
    private final ExecutorService embedWorkers = Executors.newVirtualThreadPerTaskExecutor();
    private final Duration timeout;
    private final int historyTurns;
    private final int contextChunks;
    private final int factsOnlyGuides;
    private final double entityThreshold;
    private final Limits limits;

    public ChatService(ChatRepository repo, RagRepository rag, PlaceRepository places, ChatModel chatModel,
                       EmbeddingModel embedding, WeatherService weather, TransactionTemplate tx, JsonMapper json,
                       Clock clock,
                       @Value("${app.ai.chat.max-concurrent:2}") int maxConcurrent,
                       @Value("${app.ai.chat.queue-wait:10s}") Duration queueWait,
                       @Value("${app.ai.chat.timeout:240s}") Duration timeout,
                       @Value("${app.ai.chat.embed-timeout:15s}") Duration embedTimeout,
                       @Value("${app.ai.chat.heartbeat:5s}") Duration heartbeat,
                       @Value("${app.ai.chat.history-turns:6}") int historyTurns,
                       @Value("${app.ai.chat.context-chunks:6}") int contextChunks,
                       @Value("${app.ai.chat.facts-only-guides:1}") int factsOnlyGuides,
                       @Value("${app.ai.chat.context-chars:1500}") int contextChars,
                       @Value("${app.ai.chat.chunk-chars:500}") int chunkChars,
                       @Value("${app.ai.chat.history-answer-chars:400}") int historyAnswerChars,
                       @Value("${app.ai.chat.entity-threshold:0.5}") double entityThreshold) throws IOException {
        this.repo = repo;
        this.rag = rag;
        this.places = places;
        this.chatModel = chatModel;
        this.embedding = embedding;
        this.weather = weather;
        this.tx = tx;
        this.json = json;
        this.clock = clock;
        this.systemPrompt = new ClassPathResource("prompts/chat-system.st").getContentAsString(StandardCharsets.UTF_8)
            .strip();
        this.slots = new Semaphore(maxConcurrent, true);
        this.queueWait = queueWait;
        this.embedTimeout = embedTimeout;
        this.heartbeat = heartbeat;
        this.timeout = timeout;
        this.historyTurns = historyTurns;
        this.contextChunks = contextChunks;
        this.factsOnlyGuides = factsOnlyGuides;
        this.entityThreshold = entityThreshold;
        this.limits = new Limits(contextChars, chunkChars, historyAnswerChars);
    }

    // ---------- bước kiểm tra (luồng request) ----------

    public Prepared prepare(ChatRequest req, Long userId) {
        // Kiểm nội dung trước khi tra phiên: dữ liệu sai → 400 kể cả khi phiên không tồn tại (docs/PARAMS.md).
        String question = req.isRegenerate() ? null : validMessage(req.message());
        SessionRow session = req.sessionId() == null ? null : repo.session(req.sessionId())
            .filter(s -> s.userId() == null || s.userId().equals(userId))
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy phiên chat"));
        if (req.isRegenerate()) {
            if (session == null) throw ApiException.invalidField("sessionId", "Cần phiên chat để tạo lại câu trả lời");
            // câu hỏi cuối của phiên (theo id) + các lượt trước nó; câu trả lời ghép theo reply_to
            List<MessageRow> turns = repo.recentTurns(session.id(), historyTurns + 1);
            int q = turns.size() - 1;
            while (q >= 0 && !"USER".equals(turns.get(q).role())) q--;
            if (q < 0) {
                throw ApiException.invalidField("regenerate", "Phiên chưa có câu hỏi để trả lời lại");
            }
            return new Prepared(session.id(), false, userId, turns.get(q).content(), true, turns.get(q).id(),
                List.copyOf(turns.subList(0, q)));
        }
        List<MessageRow> history = session == null ? List.of() : repo.recentTurns(session.id(), historyTurns);
        UUID id = session == null ? UUID.randomUUID() : session.id();
        return new Prepared(id, session == null, userId, question, false, null, history);
    }

    static String validMessage(String raw) {
        if (raw == null) throw ApiException.invalidField("message", "Vui lòng nhập câu hỏi");
        if (raw.length() > MAX_RAW_CHARS) {
            throw ApiException.invalidField("message", "Câu hỏi tối đa " + MAX_MESSAGE_CHARS + " ký tự");
        }
        String s = Normalizer.normalize(raw, Normalizer.Form.NFC).strip();
        if (CONTROL.matcher(s).find()) throw ApiException.invalidField("message", "Câu hỏi chứa ký tự không hợp lệ");
        if (s.isEmpty()) throw ApiException.invalidField("message", "Vui lòng nhập câu hỏi");
        if (s.codePointCount(0, s.length()) > MAX_MESSAGE_CHARS) {
            throw ApiException.invalidField("message", "Câu hỏi tối đa " + MAX_MESSAGE_CHARS + " ký tự");
        }
        return s;
    }

    // ---------- pipeline (luồng riêng) ----------

    public void run(Prepared p, Sink sink) {
        try {
            runUnsafe(p, sink);
        } catch (ClientGone | IOException e) {
            log.debug("Client ngắt kết nối chat {}", p.sessionId());
        } catch (Exception e) {
            log.warn("Chat lỗi (phiên {}): {}", p.sessionId(), e.toString(), e);
            sendQuietly(sink, "error", new ChatDtos.Error("AI_ERROR"));
        }
    }

    private void runUnsafe(Prepared p, Sink sink) throws Exception {
        long questionId = p.regenerate() ? p.questionId() : tx.execute(s -> {
            if (p.newSession()) repo.createSession(p.sessionId(), p.userId());
            return repo.insertMessage(p.sessionId(), "USER", p.question(), "[]", "{}", null);
        });

        String plain = ChatText.plain(p.question());
        Set<Intent> intents = ChatText.intents(plain);

        String category = intents.contains(Intent.RECOMMEND) ? ChatText.category(plain) : null;
        String area = intents.contains(Intent.RECOMMEND) ? repo.areaNamedIn(plain).orElse(null) : null;
        boolean recommendList = category != null || area != null;

        // Bước 4: entity — tên trong câu hỏi, không có thì địa điểm vừa nhắc trong phiên.
        List<Long> focus = repo.placesNamedIn(plain, entityThreshold, ENTITY_LIMIT);
        if (focus.isEmpty() && inheritsFocus(intents, recommendList)) focus = previousFocus(p.history());

        // Bước 5: gợi ý theo loại/khu vực.
        List<Long> recommend = recommendList ? repo.topRated(category, area, focus, RECOMMEND_LIMIT) : List.of();

        Map<Long, PlaceCard> cards = new HashMap<>();
        for (PlaceCard c : places.findCardsByIds(focus)) cards.put(c.id(), c);
        Map<Long, PlaceDoc> docs = new HashMap<>();
        List<Long> factIds = new ArrayList<>(focus);
        factIds.addAll(recommend);
        for (PlaceDoc d : rag.placesByIds(factIds)) docs.put(d.id(), d);

        // Bước 6: truy hồi.
        // Hỏi riêng giá / giờ của địa điểm đã xác định: DỮ KIỆN đã đủ, chỉ thêm ≤ facts-only-guides bài hướng dẫn
        // nhắc NGUYÊN tên địa điểm, không embed (prompt ngắn: CPU đọc ~10 token/s; ngữ cảnh lạc đề làm token đầu
        // chậm thêm ~40 s — đo D14; embed có thể chờ tới embed-timeout khi Ollama bận — review D14 vòng 9).
        List<String> priceLabels = focus.stream().filter(docs::containsKey)
            .flatMap(id -> docs.get(id).prices().stream().map(ChunkBuilder.Price::label)).toList();
        List<String> focusNames = focus.stream().filter(cards::containsKey).map(id -> cards.get(id).name()).toList();
        boolean factsOnly = factsOnly(intents, plain, focusNames, priceLabels);
        long tRetrieve = System.nanoTime();
        List<ChunkRow> chunks = factsOnly
            ? ordered(repo.guidesMentioning(ChatText.nameRuns(plain, focusNames), factsOnlyGuides))
            : retrieve(p.question(), plain, Set.copyOf(focus));
        log.info("Chat {}: truy hồi {} ms", p.sessionId(), (System.nanoTime() - tRetrieve) / 1_000_000);

        Set<Long> placeIds = new LinkedHashSet<>(focus);
        placeIds.addAll(recommend);
        for (ChunkRow c : chunks) if (c.placeId() != null) placeIds.add(c.placeId());
        Set<Long> missing = new LinkedHashSet<>(placeIds);
        missing.removeAll(cards.keySet());
        for (PlaceCard c : places.findCardsByIds(missing)) cards.put(c.id(), c);
        List<String> facts = new ArrayList<>();
        Map<String, Source> sources = new LinkedHashMap<>();
        for (Long id : focus) {
            PlaceDoc d = docs.get(id);
            PlaceCard c = cards.get(id);
            if (d == null || c == null) continue;
            facts.add(focusFact(d, c));
            sources.put("P" + id, new Source("P" + id, id, c.slug(), c.name(), true));
        }
        for (Long id : recommend) {
            PlaceCard c = cards.get(id);
            if (c == null) continue;
            facts.add(recommendFact(c));
            sources.putIfAbsent("P" + id, new Source("P" + id, id, c.slug(), c.name(), null));
        }
        if (intents.contains(Intent.WEATHER)) facts.add(weatherFact());

        List<Block> context = new ArrayList<>();
        for (ChunkRow c : chunks) {
            String key = c.placeId() != null ? "P" + c.placeId() : "G" + c.id();
            context.add(new Block(key, "REVIEWS".equals(c.sourceType()), c.content()));
            if (c.placeId() != null) {
                PlaceCard card = cards.get(c.placeId());
                if (card != null) sources.putIfAbsent(key, new Source(key, card.id(), card.slug(), card.name(), null));
            } else {
                sources.putIfAbsent(key, new Source(key, null, null, firstLine(c.content()), null));
            }
        }
        List<Source> sourceList = List.copyOf(sources.values());
        sink.send("meta", new Meta(p.sessionId(), sourceList));

        // Bước 7–8: prompt + stream, tối đa {@code max-concurrent} câu cùng lúc.
        if (!acquireSlot(sink)) {
            sink.send("error", new ChatDtos.Error("AI_BUSY"));
            return;
        }
        String answer;
        try {
            var messages = PromptBuilder.build(systemPrompt, turns(p.history()), facts, context, today(),
                p.question(), limits);
            int promptChars = messages.stream().mapToInt(m -> m.getText().length()).sum();
            long t0 = System.nanoTime();
            answer = streamAnswer(new Prompt(messages), sink);
            log.info("Chat {}: prompt {} ký tự ({} tin), {} ms, trả lời {} ký tự", p.sessionId(), promptChars,
                messages.size(), (System.nanoTime() - t0) / 1_000_000, answer == null ? -1 : answer.length());
        } finally {
            slots.release();
        }
        if (answer == null) return;
        if (answer.isBlank()) {
            sink.send("error", new ChatDtos.Error("AI_ERROR"));
            return;
        }

        // Bước 9: hậu kiểm số tiền với giá trong DB của các địa điểm làm nguồn; lưu.
        List<Warning> warnings = PriceAudit.mismatches(answer, repo.priceRanges(placeIds)).stream()
            .map(t -> new Warning("PRICE_MISMATCH", t)).toList();
        boolean suggestPlanner = intents.contains(Intent.ITINERARY);
        // Thẻ: địa điểm được hỏi / gợi ý; chỉ khi không có mới lấy địa điểm của chunk truy hồi.
        List<Long> cardIds = factIds.isEmpty()
            ? sourceList.stream().map(Source::placeId).filter(java.util.Objects::nonNull).toList() : factIds;
        List<PlaceCard> placeCards = cardIds.stream().distinct().filter(cards::containsKey).map(cards::get)
            .limit(PLACES_IN_DONE).toList();
        String sourcesJson = json.writeValueAsString(sourceList);
        // `places`: id thẻ đã gửi trong `done` để GET …/messages (D15) dựng lại đúng các thẻ đó
        String metaJson = json.writeValueAsString(Map.of("warnings", warnings, "suggestPlanner", suggestPlanner,
            "places", placeCards.stream().map(PlaceCard::id).toList()));
        String content = answer;
        // Khoá phiên rồi thay câu trả lời cũ CỦA ĐÚNG câu hỏi này (reply_to): "tạo lại" bấm hai lần, hoặc "tạo lại"
        // khi câu trả lời đầu còn đang stream, vẫn chỉ còn một câu; câu trả lời của câu hỏi khác không bị đụng
        // (review D14 vòng 1–2).
        Long messageId = tx.execute(s -> {
            repo.lockSession(p.sessionId());
            repo.deleteAnswersOf(p.sessionId(), questionId);
            return repo.insertMessage(p.sessionId(), "ASSISTANT", content, sourcesJson, metaJson, questionId);
        });
        sink.send("done", new Done(messageId, warnings, placeCards, suggestPlanner));
    }

    /** Stream câu trả lời, gửi từng token. Trả null nếu đã gửi event lỗi (hết giờ / Ollama lỗi). */
    private String streamAnswer(Prompt prompt, Sink sink) throws IOException {
        long deadline = System.nanoTime() + timeout.toNanos();
        Flux<Object> answerFlux = chatModel.stream(prompt)
            .timeout(Mono.delay(timeout), r -> Mono.delay(Duration.ofNanos(Math.max(0, deadline - System.nanoTime()))))
            .cast(Object.class);
        // Heartbeat xen giữa các token (đọc prompt trên CPU mất tới ~80 s chưa có token nào): client đã đóng tab thì
        // lần ping kế tiếp lỗi → đóng stream → huỷ request tới Ollama, trả slot (review D14).
        Sinks.Empty<Void> finished = Sinks.empty();
        Flux<Object> pings = Flux.interval(heartbeat, heartbeat).map(i -> (Object) PING)
            .takeUntilOther(finished.asMono());
        Flux<Object> flux = Flux.merge(answerFlux.doFinally(sig -> finished.tryEmitEmpty()), pings);
        StringBuilder answer = new StringBuilder();
        try (Stream<Object> stream = flux.toStream(16)) {
            var it = stream.iterator();
            while (it.hasNext()) {
                Object item = it.next();
                if (item == PING) {
                    try {
                        sink.ping();
                    } catch (IOException e) {
                        throw new ClientGone();
                    }
                    continue;
                }
                String t = text((ChatResponse) item);
                if (t.isEmpty()) continue;
                if (answer.isEmpty()) {
                    log.info("Token đầu sau {} ms", (System.nanoTime() - deadline + timeout.toNanos()) / 1_000_000);
                }
                answer.append(t);
                try {
                    sink.send("token", new Token(t));
                } catch (IOException e) {
                    throw new ClientGone(); // đóng stream → huỷ request tới Ollama
                }
            }
        } catch (ClientGone e) {
            throw e;
        } catch (RuntimeException e) {
            Throwable cause = Exceptions.unwrap(e);
            if (cause instanceof TimeoutException) {
                log.warn("Chat quá hạn {} (đã nhận {} ký tự)", timeout, answer.length());
                sink.send("error", new ChatDtos.Error("AI_TIMEOUT"));
            } else {
                log.warn("Gọi LLM lỗi: {}", cause.toString());
                sink.send("error", new ChatDtos.Error("AI_ERROR"));
            }
            return null;
        }
        return answer.toString();
    }

    private static final Object PING = new Object();

    /** Chờ slot tối đa {@code queue-wait}, ping client giữa các lần chờ (client ngắt → ClientGone). */
    private boolean acquireSlot(Sink sink) throws InterruptedException {
        long end = System.nanoTime() + queueWait.toNanos();
        while (true) {
            long left = end - System.nanoTime();
            if (left <= 0) return false;
            if (slots.tryAcquire(Math.min(left, heartbeat.toNanos()), TimeUnit.NANOSECONDS)) return true;
            try {
                sink.ping();
            } catch (IOException e) {
                throw new ClientGone();
            }
        }
    }

    private static String text(ChatResponse r) {
        if (r == null || r.getResult() == null || r.getResult().getOutput() == null) return "";
        String t = r.getResult().getOutput().getText();
        return t == null ? "" : t;
    }

    /**
     * Bước 6: vector top 20 + FTS top 20 → RRF (k = 60) → top {@code contextChunks}; bỏ chunk PLACE của entity.
     */
    private List<ChunkRow> retrieve(String question, String plain, Set<Long> focus) {
        List<Long> byVector = List.of();
        try {
            // Hạn riêng cho embed (Ollama đang sinh câu khác thì embed có thể chờ lâu): hết hạn → chỉ dùng FTS.
            Future<float[]> f = embedWorkers.submit(() -> embedding.embed(question));
            try {
                byVector = repo.vectorSearch(f.get(embedTimeout.toMillis(), TimeUnit.MILLISECONDS), RETRIEVE_EACH);
            } finally {
                f.cancel(true);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.info("Embed câu hỏi lỗi / quá {}, chỉ dùng FTS: {}", embedTimeout, e.toString());
        }
        List<Long> byText = repo.textSearch(ChatText.keywords(plain, 12), RETRIEVE_EACH);
        List<ChunkRow> out = new ArrayList<>();
        for (ChunkRow c : ordered(rrf(byVector, byText))) {
            if ("PLACE".equals(c.sourceType()) && focus.contains(c.placeId())) continue; // đã có trong DỮ KIỆN
            out.add(c);
            if (out.size() >= contextChunks) break;
        }
        return out;
    }

    /** Chunk theo đúng thứ tự {@code ids} (bỏ id không còn). */
    private List<ChunkRow> ordered(List<Long> ids) {
        Map<Long, ChunkRow> rows = new HashMap<>();
        for (ChunkRow c : repo.chunks(ids)) rows.put(c.id(), c);
        return ids.stream().map(rows::get).filter(java.util.Objects::nonNull).toList();
    }

    /**
     * Bỏ truy hồi khi câu chỉ hỏi giá/giờ (intent ⊆ {PRICE, HOURS}) CỦA CHÍNH các địa điểm đã xác định: sau khi bỏ
     * từ dừng, từ hỏi giá/giờ và tên các địa điểm đó thì không còn từ nội dung nào. "Khách sạn gần Cầu Rồng giá bao
     * nhiêu?", "Thuê xe máy giá bao nhiêu?" (địa điểm thừa hưởng) vẫn truy hồi (review D14 vòng 4).
     */
    static boolean factsOnly(Set<Intent> intents, String plain, List<String> focusNames, List<String> priceLabels) {
        return !focusNames.isEmpty() && FACT_INTENTS.containsAll(intents)
            && ChatText.residual(plain, focusNames, priceLabels).isEmpty();
    }

    /** Reciprocal Rank Fusion: điểm = Σ 1 / (k + hạng), hạng bắt đầu từ 1; hoà điểm → id nhỏ trước. */
    static List<Long> rrf(List<Long> a, List<Long> b) {
        Map<Long, Double> score = new HashMap<>();
        for (List<Long> list : List.of(a, b)) {
            for (int i = 0; i < list.size(); i++) score.merge(list.get(i), 1.0 / (RRF_K + i + 1), Double::sum);
        }
        return score.entrySet().stream()
            .sorted(Map.Entry.<Long, Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
            .map(Map.Entry::getKey).toList();
    }

    /** Địa điểm `focus` trong tin trả lời gần nhất của phiên (câu nối tiếp "còn giờ mở cửa thì sao?"). */
    private List<Long> previousFocus(List<MessageRow> history) {
        for (int i = history.size() - 1; i >= 0; i--) {
            MessageRow m = history.get(i);
            if (!"ASSISTANT".equals(m.role())) continue;
            try {
                List<Source> src = json.readValue(m.sourcesJson(), new TypeReference<List<Source>>() {});
                List<Long> ids = src.stream().filter(s -> Boolean.TRUE.equals(s.focus()) && s.placeId() != null)
                    .map(Source::placeId).limit(ENTITY_LIMIT).toList();
                if (!ids.isEmpty()) return ids;
            } catch (RuntimeException e) {
                log.debug("sources hỏng ở tin {}: {}", m.id(), e.toString());
            }
        }
        return List.of();
    }

    private static List<Turn> turns(List<MessageRow> history) {
        return history.stream().map(m -> new Turn("USER".equals(m.role()), m.content())).toList();
    }

    static String focusFact(PlaceDoc d, PlaceCard c) {
        StringBuilder sb = new StringBuilder("[P").append(d.id()).append("] ").append(ChunkBuilder.placeHeader(d));
        sb.append("\nĐánh giá: ").append(rating(c)).append('.');
        if (d.description() != null && !d.description().isBlank()) {
            sb.append("\nMô tả: ").append(PromptBuilder.cut(d.description().strip(), DESCRIPTION_CHARS));
        }
        return sb.toString();
    }

    static String recommendFact(PlaceCard c) {
        String price = c.priceFrom() == null ? "chưa có dữ liệu giá" : "giá từ " + ChunkBuilder.vnd(c.priceFrom()) + " đ";
        return "[P" + c.id() + "] " + c.name() + " — " + CATEGORY.getOrDefault(c.category(), c.category())
            + " — khu " + c.area().name() + "; " + price + "; đánh giá " + rating(c) + ".";
    }

    private static String rating(PlaceCard c) {
        if (c.reviewCount() == 0) return "chưa có đánh giá";
        return String.format(Locale.ROOT, "%.1f/5 (%d đánh giá)", c.avgRating(), c.reviewCount()).replace('.', ',');
    }

    private String weatherFact() {
        try {
            List<DayForecast> days = weather.forecast().days();
            StringBuilder sb = new StringBuilder("Dự báo thời tiết Đà Nẵng (Open-Meteo): ");
            for (int i = 0; i < days.size(); i++) {
                DayForecast d = days.get(i);
                if (i > 0) sb.append("; ");
                sb.append(d.date().format(DM)).append(' ').append(weatherText(d.code())).append(' ')
                    .append(Math.round(d.tMin())).append('–').append(Math.round(d.tMax())).append("°C");
                if (d.rainProb() != null) sb.append(", khả năng mưa ").append(d.rainProb()).append('%');
            }
            return sb.append('.').toString();
        } catch (RuntimeException e) {
            log.info("Không lấy được dự báo cho chat: {}", e.toString());
            return "Dự báo thời tiết: hiện không lấy được dữ liệu.";
        }
    }

    static String weatherText(int code) {
        if (code == 0) return "trời quang";
        if (code <= 3) return "có mây";
        if (code == 45 || code == 48) return "sương mù";
        if (code >= 51 && code <= 57) return "mưa phùn";
        if (code >= 61 && code <= 67) return "mưa";
        if (code >= 80 && code <= 82) return "mưa rào";
        if (code >= 95) return "dông";
        return "thời tiết khác";
    }

    private String today() {
        LocalDate d = LocalDate.now(clock);
        return DOW[d.getDayOfWeek().getValue()] + ", " + d.format(DMY);
    }

    private static String firstLine(String content) {
        int nl = content.indexOf('\n');
        return PromptBuilder.cut(nl < 0 ? content : content.substring(0, nl), 80);
    }

    private static void sendQuietly(Sink sink, String event, Object data) {
        try {
            sink.send(event, data);
        } catch (IOException | RuntimeException ignored) {
            // client đã ngắt
        }
    }

    @PreDestroy
    void stopWorkers() {
        embedWorkers.shutdownNow();
    }

    /** Client đóng kết nối giữa chừng. */
    static final class ClientGone extends RuntimeException {
        ClientGone() {
            super(null, null, false, false);
        }
    }
}
