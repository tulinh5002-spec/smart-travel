package vn.smarttravel.ai.chat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import reactor.core.publisher.Flux;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;
import vn.smarttravel.ai.rag.RagIndexer;
import vn.smarttravel.ai.service.AiStatus;
import vn.smarttravel.auth.repo.UserRepository;
import vn.smarttravel.auth.service.TokenService;
import vn.smarttravel.place.seed.SeedService;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Lịch sử chat (D15): danh sách / đọc / đổi tên / xoá phiên và lượt hỏi trong giờ, trên seed thật + ChatModel giả. */
@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {"app.ai.chat.timeout=3s", "app.ai.chat.queue-wait=1s",
    "app.ai.chat.heartbeat=200ms"})
class ChatSessionControllerIT {

    @Autowired MockMvc mvc;
    @Autowired SeedService seed;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired RagIndexer indexer;
    @Autowired UserRepository users;
    @Autowired TokenService tokens;

    @MockitoBean ChatModel chatModel;
    @MockitoBean AiStatus aiStatus;

    private static int ipCounter;
    private String ip;
    private volatile String reply = "Câu trả lời thử.";

    record Event(String name, JsonNode data) {}

    @BeforeEach
    void setUp() throws Exception {
        indexer.awaitIdle();
        seed.load();
        indexer.reindexAll();
        ip = "10.8.0." + (++ipCounter);
        when(aiStatus.online()).thenReturn(true);
        when(chatModel.stream(any(Prompt.class))).thenAnswer(inv -> Flux.fromArray(reply.split("(?<= )"))
            .map(t -> new ChatResponse(List.of(new Generation(new AssistantMessage(t))))));
    }

    @AfterEach
    void cleanUp() throws Exception {
        indexer.awaitIdle();
        jdbc.sql("DELETE FROM chat_session").update();
        jdbc.sql("DELETE FROM app_user WHERE email LIKE 'it-chatsess-%'").update();
        jdbc.sql("DELETE FROM rag_chunk").update();
        jdbc.sql("DELETE FROM place").update();
        jdbc.sql("DELETE FROM area").update();
        jdbc.sql("DELETE FROM tag").update();
    }

    // ---------- GET …/messages ----------

    @Test
    void messagesPairQuestionsWithLatestAnswerAndRebuildDoneCards() throws Exception {
        long bana = placeId("ba-na-hills");
        reply = "Vé người lớn Bà Nà Hills là 123.456 đ [P" + bana + "].";
        List<Event> first = chat(null, "Giá vé Bà Nà Hills bao nhiêu?", null);
        UUID s = sessionOf(first);
        JsonNode done = first.getLast().data();
        assertThat(done.get("warnings").get(0).get("code").asString()).isEqualTo("PRICE_MISMATCH");

        reply = "Lịch trình 3 ngày: ngày 1 đi biển.";
        chat(s, "Lập lịch trình Đà Nẵng 3 ngày 2 đêm", null);
        // "tạo lại" câu cuối: chỉ còn câu trả lời mới nhất
        reply = "Lịch trình mới: ngày 1 đi Bà Nà.";
        List<Event> regen = send(body(s, null, true), null);
        assertThat(regen.getLast().name()).isEqualTo("done");

        JsonNode list = getJson("/api/v1/chat/sessions/" + s + "/messages", null);
        assertThat(list).hasSize(4);
        assertThat(roles(list)).containsExactly("USER", "ASSISTANT", "USER", "ASSISTANT");
        assertThat(list.get(0).get("content").asString()).isEqualTo("Giá vé Bà Nà Hills bao nhiêu?");
        JsonNode a1 = list.get(1);
        assertThat(a1.get("id").asLong()).isEqualTo(done.get("messageId").asLong());
        assertThat(a1.get("content").asString()).contains("123.456 đ");
        assertThat(a1.get("sources").get(0).get("slug").asString()).isEqualTo("ba-na-hills");
        // đúng các thẻ đã gửi trong `done`
        assertThat(slugs(a1.get("places"))).isEqualTo(slugs(done.get("places")));
        assertThat(a1.get("warnings").get(0).get("code").asString()).isEqualTo("PRICE_MISMATCH");
        assertThat(a1.get("warnings").get(0).get("text").asString()).isEqualTo("123.456 đ");
        assertThat(a1.get("suggestPlanner").asBoolean()).isFalse();
        JsonNode a2 = list.get(3);
        assertThat(a2.get("content").asString()).isEqualTo("Lịch trình mới: ngày 1 đi Bà Nà.");
        assertThat(a2.get("id").asLong()).isEqualTo(regen.getLast().data().get("messageId").asLong());
        assertThat(a2.get("suggestPlanner").asBoolean()).isTrue();
        assertThat(list.get(0).get("createdAt").asString()).isNotBlank();
    }

    @Test
    void questionWithoutAnswerStandsAloneAndOldRowsFallBackToSourcePlaces() throws Exception {
        long bana = placeId("ba-na-hills");
        long hoian = placeId("pho-co-hoi-an");
        UUID s = UUID.randomUUID();
        jdbc.sql("INSERT INTO chat_session (id) VALUES (:s)").param("s", s).update();
        long q1 = insert(s, "USER", "Câu cũ", "[]", "{}", null);
        // bản ghi trước D15: meta chưa có `places` → lấy địa điểm đầu của nguồn
        String sources = "[{\"key\":\"P" + bana + "\",\"placeId\":" + bana + ",\"slug\":\"ba-na-hills\",\"name\":\"Bà Nà\"},"
            + "{\"key\":\"G1\",\"name\":\"Cẩm nang\"},"
            + "{\"key\":\"P" + hoian + "\",\"placeId\":" + hoian + ",\"slug\":\"pho-co-hoi-an\",\"name\":\"Hội An\"}]";
        insert(s, "ASSISTANT", "Trả lời cũ", sources, "{\"warnings\":[],\"suggestPlanner\":false}", q1);
        insert(s, "USER", "Câu chưa có trả lời", "[]", "{}", null);

        JsonNode list = getJson("/api/v1/chat/sessions/" + s + "/messages", null);
        assertThat(roles(list)).containsExactly("USER", "ASSISTANT", "USER");
        assertThat(slugs(list.get(1).get("places"))).containsExactly("ba-na-hills", "pho-co-hoi-an");
        assertThat(list.get(1).get("warnings")).isEmpty();

        // địa điểm đã ẩn không hiện thẻ
        jdbc.sql("UPDATE place SET status = 'DRAFT' WHERE id = :id").param("id", hoian).update();
        JsonNode again = getJson("/api/v1/chat/sessions/" + s + "/messages", null);
        assertThat(slugs(again.get(1).get("places"))).containsExactly("ba-na-hills");
    }

    @Test
    void latestOfTwoAnswersWinsAndStoredCardsBeatSourceOrder() throws Exception {
        long bana = placeId("ba-na-hills");
        long hoian = placeId("pho-co-hoi-an");
        UUID s = UUID.randomUUID();
        jdbc.sql("INSERT INTO chat_session (id) VALUES (:s)").param("s", s).update();
        long q = insert(s, "USER", "Câu hỏi", "[]", "{}", null);
        String sources = "[{\"key\":\"P" + bana + "\",\"placeId\":" + bana + ",\"slug\":\"ba-na-hills\",\"name\":\"Bà Nà\"},"
            + "{\"key\":\"P" + hoian + "\",\"placeId\":" + hoian + ",\"slug\":\"pho-co-hoi-an\",\"name\":\"Hội An\"}]";
        // hai câu trả lời cho cùng một câu hỏi (hai lần trả lời chạy chen nhau): chỉ lấy câu mới nhất
        insert(s, "ASSISTANT", "Trả lời cũ", sources, "{}", q);
        // thẻ đã gửi trong `done` chỉ có Hội An dù Bà Nà đứng đầu nguồn
        insert(s, "ASSISTANT", "Trả lời mới", sources, "{\"places\":[" + hoian + "]}", q);

        JsonNode list = getJson("/api/v1/chat/sessions/" + s + "/messages", null);
        assertThat(roles(list)).containsExactly("USER", "ASSISTANT");
        assertThat(list.get(1).get("content").asString()).isEqualTo("Trả lời mới");
        assertThat(slugs(list.get(1).get("places"))).containsExactly("pho-co-hoi-an");
    }

    @Test
    void sessionOfAnotherUserIsNotFoundButGuestSessionIsOpenToItsLink() throws Exception {
        String alice = user("alice");
        String bob = user("bob");
        UUID owned = sessionOf(chat(null, "Ăn gì ngon?", alice));
        UUID guest = sessionOf(chat(null, "Đi đâu chơi?", null));

        call(get("/api/v1/chat/sessions/" + owned + "/messages"), alice).andExpect(status().isOk());
        call(get("/api/v1/chat/sessions/" + owned + "/messages"), bob).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        call(get("/api/v1/chat/sessions/" + owned + "/messages"), null).andExpect(status().isNotFound());
        call(patch("/api/v1/chat/sessions/" + owned).contentType(MediaType.APPLICATION_JSON)
            .content("{\"title\":\"Của Bob\"}"), bob).andExpect(status().isNotFound());
        call(delete("/api/v1/chat/sessions/" + owned), bob).andExpect(status().isNotFound());
        assertThat(sessionExists(owned)).isTrue();
        assertThat(title(owned)).isNull();

        call(get("/api/v1/chat/sessions/" + guest + "/messages"), null).andExpect(status().isOk());
        call(get("/api/v1/chat/sessions/" + guest + "/messages"), bob).andExpect(status().isOk());
        call(get("/api/v1/chat/sessions/" + UUID.randomUUID() + "/messages"), null).andExpect(status().isNotFound());
        call(get("/api/v1/chat/sessions/khong-phai-uuid/messages"), null).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    // ---------- GET /chat/sessions ----------

    @Test
    void listShowsOnlyOwnSessionsNewestFirstWithFirstQuestionAsDefaultTitle() throws Exception {
        String alice = user("alice");
        String bob = user("bob");
        UUID older = sessionOf(chat(null, "  Ăn gì\n\nngon   ở Hải Châu?  ", alice));
        String longQuestion = "Đà Nẵng ".repeat(20).strip() + "?";
        UUID newer = sessionOf(chat(null, longQuestion, alice));
        chat(null, "Của Bob", bob);
        chat(null, "Của khách", null);
        jdbc.sql("UPDATE chat_session SET updated_at = now() - interval '1 hour' WHERE id = :s").param("s", older).update();

        call(get("/api/v1/chat/sessions"), null).andExpect(status().isUnauthorized());
        JsonNode list = getJson("/api/v1/chat/sessions", alice);
        assertThat(list).hasSize(2);
        assertThat(list.get(0).get("id").asString()).isEqualTo(newer.toString());
        assertThat(list.get(0).get("title").asString()).hasSize(60).startsWith("Đà Nẵng Đà Nẵng");
        assertThat(list.get(1).get("title").asString()).isEqualTo("Ăn gì ngon ở Hải Châu?");
        assertThat(list.get(1).get("updatedAt").asString()).isNotBlank();

        // hỏi tiếp trong phiên cũ → lên đầu
        chat(older, "Còn quán cà phê?", alice);
        assertThat(getJson("/api/v1/chat/sessions", alice).get(0).get("id").asString()).isEqualTo(older.toString());
    }

    // ---------- PATCH ----------

    @Test
    void renameValidatesTitleAndShowsInList() throws Exception {
        String alice = user("alice");
        UUID s = sessionOf(chat(null, "Ăn gì ngon?", alice));
        String path = "/api/v1/chat/sessions/" + s;

        rename(path, alice, "  Ẩm thực Đà Nẵng  ").andExpect(status().isNoContent());
        assertThat(getJson("/api/v1/chat/sessions", alice).get(0).get("title").asString()).isEqualTo("Ẩm thực Đà Nẵng");

        rename400(path, alice, "   ");
        rename400(path, alice, null);
        rename400(path, alice, "a".repeat(61));
        rename400(path, alice, "Tên\u202Eđảo");
        rename400(path, alice, "Tên\u2028xuống dòng");
        rename400(path, alice, "Tab\tbên trong");
        // 60 emoji (120 đơn vị UTF-16) và emoji ghép ZWJ hợp lệ
        rename(path, alice, "😀".repeat(60)).andExpect(status().isNoContent());
        rename(path, alice, "Gia đình 👨\u200D👩\u200D👧").andExpect(status().isNoContent());
        assertThat(title(s)).isEqualTo("Gia đình 👨\u200D👩\u200D👧");

        // phiên của khách: ai có id cũng đổi được tên
        UUID guest = sessionOf(chat(null, "Đi đâu?", null));
        rename("/api/v1/chat/sessions/" + guest, null, "Của khách").andExpect(status().isNoContent());
        assertThat(title(guest)).isEqualTo("Của khách");
    }

    // ---------- DELETE ----------

    @Test
    void deleteRemovesSessionWithMessagesAndDeleteAllOnlyTouchesOwnSessions() throws Exception {
        String alice = user("alice");
        String bob = user("bob");
        UUID a1 = sessionOf(chat(null, "Một", alice));
        UUID a2 = sessionOf(chat(null, "Hai", alice));
        UUID b1 = sessionOf(chat(null, "Của Bob", bob));
        UUID guest = sessionOf(chat(null, "Của khách", null));

        call(delete("/api/v1/chat/sessions/" + a1), alice).andExpect(status().isNoContent());
        assertThat(sessionExists(a1)).isFalse();
        assertThat(jdbc.sql("SELECT count(*) FROM chat_message WHERE session_id = :s").param("s", a1)
            .query(Long.class).single()).isZero();
        call(get("/api/v1/chat/sessions/" + a1 + "/messages"), alice).andExpect(status().isNotFound());
        call(delete("/api/v1/chat/sessions/" + a1), alice).andExpect(status().isNotFound());

        call(delete("/api/v1/chat/sessions"), null).andExpect(status().isUnauthorized());
        call(delete("/api/v1/chat/sessions"), alice).andExpect(status().isNoContent());
        assertThat(sessionExists(a2)).isFalse();
        assertThat(sessionExists(b1)).isTrue();
        assertThat(sessionExists(guest)).isTrue();

        call(delete("/api/v1/chat/sessions/" + guest), null).andExpect(status().isNoContent());
        assertThat(sessionExists(guest)).isFalse();
    }

    // ---------- GET /chat/quota ----------

    @Test
    void quotaCountsTheSameBucketAsChatPerIpOrUser() throws Exception {
        JsonNode fresh = getJson("/api/v1/chat/quota", null);
        assertThat(fresh.get("used").asInt()).isZero();
        assertThat(fresh.get("limit").asInt()).isEqualTo(20);
        assertThat(fresh.get("resetAt").isNull()).isTrue();

        chat(null, "Ăn gì?", null);
        chat(null, "Đi đâu?", null);
        JsonNode guest = getJson("/api/v1/chat/quota", null);
        assertThat(guest.get("used").asInt()).isEqualTo(2);
        OffsetDateTime resetAt = OffsetDateTime.parse(guest.get("resetAt").asString());
        OffsetDateTime now = FixedClockTestConfiguration.NOW.toOffsetDateTime();
        assertThat(resetAt).isAfter(now.plusMinutes(55)).isBefore(now.plusMinutes(61));

        // user tính theo id, không chung bộ đếm với IP
        String alice = user("alice");
        JsonNode user = getJson("/api/v1/chat/quota", alice);
        assertThat(user.get("used").asInt()).isZero();
        assertThat(user.get("limit").asInt()).isEqualTo(60);
        chat(null, "Hỏi khi đã đăng nhập", alice);
        assertThat(getJson("/api/v1/chat/quota", alice).get("used").asInt()).isEqualTo(1);
        assertThat(getJson("/api/v1/chat/quota", null).get("used").asInt()).isEqualTo(2);

        // AI tắt: không tính lượt
        when(aiStatus.online()).thenReturn(false);
        assertThat(chat(null, "Lúc AI tắt", null).getFirst().data().get("code").asString()).isEqualTo("AI_UNAVAILABLE");
        assertThat(getJson("/api/v1/chat/quota", null).get("used").asInt()).isEqualTo(2);
    }

    // ---------- tiện ích ----------

    private List<Event> chat(UUID session, String message, String token) throws Exception {
        return send(body(session, message, null), token);
    }

    private List<Event> send(Map<String, Object> body, String token) throws Exception {
        MvcResult res = mvc.perform(withIp(post("/api/v1/chat/messages").contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM).content(json.writeValueAsString(body)), token))
            .andExpect(request().asyncStarted()).andReturn();
        res.getAsyncResult(15_000);
        mvc.perform(asyncDispatch(res)).andExpect(status().isOk());
        return parse(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private ResultActions call(MockHttpServletRequestBuilder b, String token) throws Exception {
        return mvc.perform(withIp(b, token));
    }

    private JsonNode getJson(String path, String token) throws Exception {
        String body = call(get(path), token).andExpect(status().isOk()).andReturn().getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(body);
    }

    private ResultActions rename(String path, String token, String title) throws Exception {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("title", title);
        return call(patch(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(b)), token);
    }

    private void rename400(String path, String token, String title) throws Exception {
        rename(path, token, title).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.errors[0].field").value("title"));
    }

    private MockHttpServletRequestBuilder withIp(MockHttpServletRequestBuilder b, String token) {
        MockHttpServletRequestBuilder r = b.with(req -> {
            req.setRemoteAddr(ip);
            return req;
        });
        return token == null ? r : r.header("Authorization", "Bearer " + token);
    }

    private static Map<String, Object> body(UUID session, String message, Boolean regenerate) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (session != null) m.put("sessionId", session.toString());
        if (message != null) m.put("message", message);
        if (regenerate != null) m.put("regenerate", regenerate);
        return m;
    }

    private List<Event> parse(String sse) {
        List<Event> out = new ArrayList<>();
        for (String block : sse.split("\n\n")) {
            String name = null;
            StringBuilder data = new StringBuilder();
            for (String line : block.split("\n")) {
                if (line.startsWith("event:")) name = line.substring(6).strip();
                if (line.startsWith("data:")) data.append(line.substring(5));
            }
            if (name != null) out.add(new Event(name, json.readTree(data.toString())));
        }
        return out;
    }

    private static UUID sessionOf(List<Event> events) {
        return UUID.fromString(events.getFirst().data().get("sessionId").asString());
    }

    private static List<String> roles(JsonNode list) {
        List<String> out = new ArrayList<>();
        for (JsonNode m : list) out.add(m.get("role").asString());
        return out;
    }

    private static List<String> slugs(JsonNode places) {
        List<String> out = new ArrayList<>();
        for (JsonNode p : places) out.add(p.get("slug").asString());
        return out;
    }

    private long insert(UUID s, String role, String content, String sources, String meta, Long replyTo) {
        return jdbc.sql("""
                INSERT INTO chat_message (session_id, role, content, sources, meta, reply_to)
                VALUES (:s, :r, :c, CAST(:src AS jsonb), CAST(:m AS jsonb), :rt) RETURNING id""")
            .param("s", s).param("r", role).param("c", content).param("src", sources).param("m", meta)
            .param("rt", replyTo).query(Long.class).single();
    }

    private boolean sessionExists(UUID s) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM chat_session WHERE id = :s)").param("s", s)
            .query(Boolean.class).single();
    }

    private String title(UUID s) {
        return jdbc.sql("SELECT title FROM chat_session WHERE id = :s").param("s", s)
            .query().singleRow().get("title") instanceof String t ? t : null;
    }

    private long placeId(String slug) {
        return jdbc.sql("SELECT id FROM place WHERE slug = :s").param("s", slug).query(Long.class).single();
    }

    private String user(String name) {
        var u = users.insert("it-chatsess-" + name + "-" + UUID.randomUUID() + "@test.local", "x", name, "USER");
        return tokens.issueAccessToken(u);
    }
}
