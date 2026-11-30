package vn.smarttravel.review.web;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.ai.rag.RagIndexer;
import vn.smarttravel.TestcontainersConfiguration;
import vn.smarttravel.auth.repo.UserRepository;
import vn.smarttravel.auth.service.TokenService;
import vn.smarttravel.place.seed.SeedService;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
@AutoConfigureMockMvc
class ReviewControllerIT {

    private static final String GOOD = "Cảnh đẹp, đáng để ghé thăm";

    @Autowired MockMvc mvc;
    @Autowired SeedService seed;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired TokenService tokens;
    @Autowired RagIndexer indexer;

    long baNa;

    @BeforeEach
    void load() {
        seed.load();
        baNa = placeId("ba-na-hills");
    }

    @AfterEach
    void cleanUp() throws Exception {
        // Review đổi → index nền ghi rag_chunk; xoá place (cascade rag_chunk) song song từng deadlock.
        indexer.awaitIdle();
        jdbc.sql("DELETE FROM place").update();
        jdbc.sql("DELETE FROM area").update();
        jdbc.sql("DELETE FROM tag").update();
        jdbc.sql("DELETE FROM app_user WHERE email LIKE 'rv-%'").update();
    }

    // ---------- tạo / sửa / xoá + avg_rating ----------

    @Test
    void createReturnsReviewAndUpdatesRating() throws Exception {
        String alice = user("Alice");
        create(alice, baNa, 5, "  " + GOOD + "  \n")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").isNumber())
            .andExpect(jsonPath("$.rating").value(5))
            .andExpect(jsonPath("$.content").value(GOOD))
            .andExpect(jsonPath("$.author.displayName").value("Alice"))
            .andExpect(jsonPath("$.mine").value(true))
            .andExpect(jsonPath("$.createdAt").isString());
        assertRating(baNa, "5.00", 1);
        mvc.perform(get("/api/v1/places/ba-na-hills"))
            .andExpect(jsonPath("$.avgRating").value(5.0))
            .andExpect(jsonPath("$.reviewCount").value(1));
    }

    @Test
    void oneReviewPerUserPerPlace() throws Exception {
        String alice = user("Alice");
        create(alice, baNa, 5, GOOD).andExpect(status().isCreated());
        create(alice, baNa, 1, GOOD).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ALREADY_REVIEWED"));
        assertRating(baNa, "5.00", 1);
    }

    @Test
    void ratingFollowsCreateUpdateDelete() throws Exception {
        String alice = user("Alice");
        String bob = user("Bob");
        String carol = user("Carol");
        long a = id(create(alice, baNa, 5, GOOD));
        long b = id(create(bob, baNa, 2, GOOD));
        create(carol, baNa, 4, GOOD);
        assertRating(baNa, "3.67", 3);

        mvc.perform(auth(put("/api/v1/reviews/" + b), bob).contentType(MediaType.APPLICATION_JSON)
                .content(body(3, "Đã sửa: tạm được thôi")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rating").value(3))
            .andExpect(jsonPath("$.content").value("Đã sửa: tạm được thôi"));
        assertRating(baNa, "4.00", 3);

        mvc.perform(auth(delete("/api/v1/reviews/" + a), alice)).andExpect(status().isNoContent());
        assertRating(baNa, "3.50", 2);
        // Xoá xong thì viết lại được
        create(alice, baNa, 1, GOOD).andExpect(status().isCreated());
        assertRating(baNa, "2.67", 3);
    }

    @Test
    void deletingLastReviewResetsRating() throws Exception {
        String alice = user("Alice");
        long a = id(create(alice, baNa, 4, GOOD));
        mvc.perform(auth(delete("/api/v1/reviews/" + a), alice)).andExpect(status().isNoContent());
        assertRating(baNa, "0.00", 0);
    }

    @Test
    void onlyOwnerCanEditOrDelete() throws Exception {
        String alice = user("Alice");
        String bob = user("Bob");
        long a = id(create(alice, baNa, 5, GOOD));
        mvc.perform(auth(put("/api/v1/reviews/" + a), bob).contentType(MediaType.APPLICATION_JSON).content(body(1, GOOD)))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(auth(delete("/api/v1/reviews/" + a), bob)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/reviews/" + a)).andExpect(status().isUnauthorized());
        mvc.perform(auth(delete("/api/v1/reviews/999999999"), alice)).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        assertRating(baNa, "5.00", 1);
    }

    @Test
    void writingNeedsLogin() throws Exception {
        mvc.perform(post("/api/v1/places/" + baNa + "/reviews").contentType(MediaType.APPLICATION_JSON).content(body(5, GOOD)))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void validatesRatingAndContent() throws Exception {
        String alice = user("Alice");
        create(alice, baNa, 5, "  ngắn quá  ").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.errors[0].field").value("content"));
        create(alice, baNa, 5, "x".repeat(1001)).andExpect(status().isBadRequest());
        create(alice, baNa, 5, "có ký tự\u0000 lạ ở đây").andExpect(status().isBadRequest());
        create(alice, baNa, 0, GOOD).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("rating"));
        create(alice, baNa, 6, GOOD).andExpect(status().isBadRequest());
        mvc.perform(auth(post("/api/v1/places/" + baNa + "/reviews"), alice).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"" + GOOD + "\"}"))
            .andExpect(status().isBadRequest());
        // Đúng biên: 10 và 1000 ký tự, có xuống dòng
        create(alice, baNa, 5, "x".repeat(1000)).andExpect(status().isCreated());
        create(alice, placeId("cau-rong"), 5, "1234\n56789").andExpect(status().isCreated());
        assertRating(baNa, "5.00", 1);
    }

    @Test
    void invisibleCharactersDoNotCountTowardMinimum() throws Exception {
        String alice = user("Alice");
        create(alice, baNa, 5, "\u200b".repeat(10)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("content"));
        create(alice, baNa, 5, "\ufeff\u00a0abc\u200bdefgh\u2060").andExpect(status().isBadRequest());
        // Emoji ghép bằng ZWJ vẫn giữ nguyên trong nội dung; ký tự vô hình ở đầu/cuối bị bỏ
        String family = new String(Character.toChars(0x1F468)) + "\u200d" + new String(Character.toChars(0x1F469))
            + "\u200d" + new String(Character.toChars(0x1F467));
        create(alice, baNa, 5, "\u200b Đi cả nhà vui " + family + "\u00a0")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.content").value("Đi cả nhà vui " + family));
    }

    @Test
    void hugeContentIsRejectedQuickly() throws Exception {
        String alice = user("Alice");
        long a = id(create(alice, baNa, 5, GOOD));
        // Trước: regex cắt khoảng trắng O(n²) → 80k dấu cách giữ thread ~39 s (POST và PUT)
        // 15k (dưới trần body 64 KB): tới được service, chặn bởi trần chuỗi thô → 400 nhanh
        String evil = "x" + " ".repeat(15_000) + "x";
        long t0 = System.nanoTime();
        create(alice, placeId("cau-rong"), 5, evil).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("content"));
        mvc.perform(auth(put("/api/v1/reviews/" + a), alice).contentType(MediaType.APPLICATION_JSON).content(body(4, evil)))
            .andExpect(status().isBadRequest());
        assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofSeconds(3));
        // 50k (vẫn dưới trần body): tới service, chặn bởi trần chuỗi thô → 400 lỗi `content`
        create(alice, placeId("cau-rong"), 5, "x" + " ".repeat(50_000) + "x").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("content"));
        // 200k: vượt trần body → 413 ở filter, không đọc body
        create(alice, placeId("cau-rong"), 5, "x" + " ".repeat(200_000) + "x").andExpect(status().isContentTooLarge())
            .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void ratingMustBeAJsonInteger() throws Exception {
        String alice = user("Alice");
        for (String rating : List.of("4.7", "\"4\"", "true", "99999999999")) {
            mvc.perform(auth(post("/api/v1/places/" + baNa + "/reviews"), alice).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"rating\":" + rating + ",\"content\":\"" + GOOD + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        mvc.perform(auth(post("/api/v1/places/" + baNa + "/reviews"), alice).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":null,\"content\":\"" + GOOD + "\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("rating"));
        assertRating(baNa, "0.00", 0);
    }

    @Test
    void htmlIsStoredAsPlainText() throws Exception {
        String html = "<img src=x onerror=alert(1)> đẹp lắm";
        create(user("Alice"), baNa, 5, html).andExpect(jsonPath("$.content").value(html));
    }

    @Test
    void draftOrMissingPlaceIs404() throws Exception {
        String alice = user("Alice");
        jdbc.sql("UPDATE place SET status = 'DRAFT' WHERE id = :id").param("id", baNa).update();
        create(alice, baNa, 5, GOOD).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/places/" + baNa + "/reviews")).andExpect(status().isNotFound());
        create(alice, 999_999_999L, 5, GOOD).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/places/abc/reviews")).andExpect(status().isBadRequest());
    }

    @Test
    void rateLimitedAfterTenNewReviewsPerDay() throws Exception {
        String alice = user("Alice");
        List<Long> ids = jdbc.sql("SELECT id FROM place WHERE status = 'PUBLISHED' ORDER BY id LIMIT 11")
            .query(Long.class).list();
        for (int i = 0; i < 10; i++) create(alice, ids.get(i), 4, GOOD).andExpect(status().isCreated());
        create(alice, ids.get(10), 4, GOOD).andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void failedCreatesDoNotUseUpDailyLimit() throws Exception {
        String alice = user("Alice");
        for (int i = 0; i < 10; i++) create(alice, baNa, 5, "ngắn").andExpect(status().isBadRequest());
        create(alice, baNa, 5, GOOD).andExpect(status().isCreated());
        for (int i = 0; i < 10; i++) create(alice, baNa, 5, GOOD).andExpect(status().isConflict());
        create(alice, placeId("cau-rong"), 5, GOOD).andExpect(status().isCreated());
    }

    // ---------- danh sách ----------

    @Test
    void listIsPublicSortedAndPaged() throws Exception {
        int[] ratings = {3, 5, 1, 4, 2, 5, 3, 4, 1, 2, 5, 4};
        for (int r : ratings) create(user("U" + r), baNa, r, GOOD).andExpect(status().isCreated());

        mvc.perform(get("/api/v1/places/" + baNa + "/reviews"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(10)))
            .andExpect(jsonPath("$.size").value(10))
            .andExpect(jsonPath("$.total").value(12))
            // mới nhất trước: review cuối cùng được tạo đứng đầu
            .andExpect(jsonPath("$.items[0].rating").value(4))
            .andExpect(jsonPath("$.items[0].mine").value(false));
        mvc.perform(get("/api/v1/places/" + baNa + "/reviews").param("page", "1"))
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[*].rating", contains(5, 3)));
        mvc.perform(get("/api/v1/places/" + baNa + "/reviews").param("sort", "high"))
            .andExpect(jsonPath("$.items[0:3].rating", contains(5, 5, 5)));
        mvc.perform(get("/api/v1/places/" + baNa + "/reviews").param("sort", "low"))
            .andExpect(jsonPath("$.items[0:2].rating", contains(1, 1)));
        mvc.perform(get("/api/v1/places/" + baNa + "/reviews").param("sort", "hot")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/places/" + baNa + "/reviews").param("page", "-1")).andExpect(status().isBadRequest());
    }

    @Test
    void ownReviewComesFirstWhenLoggedIn() throws Exception {
        String alice = user("Alice");
        create(alice, baNa, 1, GOOD);
        for (int i = 0; i < 11; i++) create(user("U" + i), baNa, 5, GOOD);
        mvc.perform(auth(get("/api/v1/places/" + baNa + "/reviews").param("sort", "high"), alice))
            .andExpect(jsonPath("$.items[0].mine").value(true))
            .andExpect(jsonPath("$.items[0].rating").value(1))
            .andExpect(jsonPath("$.items[1].mine").value(false))
            .andExpect(jsonPath("$.total").value(12));
        mvc.perform(auth(get("/api/v1/places/" + baNa + "/reviews").param("sort", "high").param("page", "1"), alice))
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[*].mine", contains(false, false)));
    }

    // ---------- báo cáo ----------

    @Test
    void threeReportsHideReviewAndRecomputeRating() throws Exception {
        String alice = user("Alice");
        long a = id(create(alice, baNa, 1, GOOD));
        create(user("Bob"), baNa, 5, GOOD);
        assertRating(baNa, "3.00", 2);

        report(user("R1"), a, "{\"reason\":\"spam\"}").andExpect(status().isNoContent());
        report(user("R2"), a, null).andExpect(status().isNoContent());
        assertThat(reviewStatus(a)).isEqualTo("VISIBLE");
        assertRating(baNa, "3.00", 2);
        report(user("R3"), a, "{}").andExpect(status().isNoContent());
        assertThat(reviewStatus(a)).isEqualTo("HIDDEN");
        assertRating(baNa, "5.00", 1);

        // Người khác không còn thấy; tác giả vẫn thấy (để sửa/xoá)
        mvc.perform(get("/api/v1/places/" + baNa + "/reviews"))
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].rating").value(5));
        mvc.perform(auth(get("/api/v1/places/" + baNa + "/reviews"), alice))
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.items[0].mine").value(true));
        // Báo cáo review đã ẩn → 404; tác giả sửa vẫn giữ trạng thái ẩn, rating không đổi
        report(user("R4"), a, null).andExpect(status().isNotFound());
        mvc.perform(auth(put("/api/v1/reviews/" + a), alice).contentType(MediaType.APPLICATION_JSON).content(body(5, GOOD)))
            .andExpect(status().isOk());
        assertThat(reviewStatus(a)).isEqualTo("HIDDEN");
        assertRating(baNa, "5.00", 1);
    }

    @Test
    void authorCannotDeleteHiddenReviewToDodgeReports() throws Exception {
        String alice = user("Alice");
        long a = id(create(alice, baNa, 1, GOOD));
        create(user("Bob"), baNa, 5, GOOD);
        for (int i = 0; i < 3; i++) report(user("R" + i), a, null).andExpect(status().isNoContent());
        // Trước: xoá (cascade xoá luôn báo cáo) rồi đăng lại → review hiện lại, rating về 3.0
        mvc.perform(auth(delete("/api/v1/reviews/" + a), alice))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REVIEW_HIDDEN"));
        create(alice, baNa, 1, GOOD).andExpect(status().isConflict());
        assertThat(reviewStatus(a)).isEqualTo("HIDDEN");
        assertThat(jdbc.sql("SELECT count(*) FROM review_report WHERE review_id = :id").param("id", a)
            .query(Integer.class).single()).isEqualTo(3);
        assertRating(baNa, "5.00", 1);
        mvc.perform(get("/api/v1/places/" + baNa + "/reviews")).andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void hidingAgainAfterUnhideRecomputesRating() throws Exception {
        long a = id(create(user("Alice"), baNa, 1, GOOD));
        create(user("Bob"), baNa, 4, GOOD);
        for (int i = 0; i < 3; i++) report(user("R" + i), a, null).andExpect(status().isNoContent());
        assertRating(baNa, "4.00", 1);
        // Admin bỏ ẩn (chưa có API) nhưng giữ report_count = 3
        jdbc.sql("UPDATE review SET status = 'VISIBLE' WHERE id = :id").param("id", a).update();
        jdbc.sql("UPDATE place SET avg_rating = 2.5, review_count = 2 WHERE id = :id").param("id", baNa).update();
        report(user("R4"), a, null).andExpect(status().isNoContent());
        assertThat(reviewStatus(a)).isEqualTo("HIDDEN");
        assertRating(baNa, "4.00", 1);
    }

    @Test
    void reportOncePerUserAndNotOwnReview() throws Exception {
        String alice = user("Alice");
        String bob = user("Bob");
        long a = id(create(alice, baNa, 4, GOOD));
        report(bob, a, null).andExpect(status().isNoContent());
        report(bob, a, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_REPORTED"));
        report(alice, a, null).andExpect(status().isForbidden());
        report(bob, 999_999_999L, null).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/reviews/" + a + "/report")).andExpect(status().isUnauthorized());
        report(user("Carol"), a, "{\"reason\":\"" + "x".repeat(301) + "\"}").andExpect(status().isBadRequest());
        assertThat(jdbc.sql("SELECT report_count FROM review WHERE id = :id").param("id", a).query(Integer.class).single())
            .isEqualTo(1);
    }

    // ---------- đồng thời ----------

    @Test
    void concurrentWritesKeepRatingConsistent() throws Exception {
        List<String> tokensList = new ArrayList<>();
        for (int i = 0; i < 12; i++) tokensList.add(user("C" + i));
        ExecutorService pool = Executors.newFixedThreadPool(12);
        try {
            List<Callable<Integer>> jobs = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                String t = tokensList.get(i);
                int rating = i % 5 + 1;
                jobs.add(() -> create(t, baNa, rating, GOOD).andReturn().getResponse().getStatus());
            }
            for (Future<Integer> f : pool.invokeAll(jobs)) assertThat(f.get()).isEqualTo(201);
        } finally {
            pool.shutdown();
        }
        // 1..5,1..5,1,2 → tổng 33 / 12 = 2.75
        assertRating(baNa, "2.75", 12);
    }

    // ---------- tiện ích ----------

    private String user(String name) {
        var u = users.insert("rv-" + UUID.randomUUID() + "@example.com", "x", name, "USER");
        return tokens.issueAccessToken(u);
    }

    private long placeId(String slug) {
        return jdbc.sql("SELECT id FROM place WHERE slug = :s").param("s", slug).query(Long.class).single();
    }

    private String reviewStatus(long reviewId) {
        return jdbc.sql("SELECT status FROM review WHERE id = :id").param("id", reviewId).query(String.class).single();
    }

    private void assertRating(long placeId, String avg, int count) {
        var row = jdbc.sql("SELECT avg_rating, review_count FROM place WHERE id = :id").param("id", placeId)
            .query((rs, i) -> List.of(rs.getBigDecimal(1), rs.getInt(2))).single();
        assertThat((BigDecimal) row.get(0)).isEqualByComparingTo(avg);
        assertThat(row.get(1)).isEqualTo(count);
    }

    private static MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder b, String token) {
        return b.header("Authorization", "Bearer " + token);
    }

    /** Body JSON; ký tự ngoài ASCII được escape `\\uXXXX` để test không phụ thuộc mã hoá của request. */
    private static String body(int rating, String content) {
        StringBuilder sb = new StringBuilder();
        for (char c : content.toCharArray()) {
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c < 0x20 || c > 0x7e) sb.append(String.format("\\u%04x", (int) c));
            else sb.append(c);
        }
        return "{\"rating\":" + rating + ",\"content\":\"" + sb + "\"}";
    }

    private ResultActions create(String token, long placeId, int rating, String content) throws Exception {
        return mvc.perform(auth(post("/api/v1/places/" + placeId + "/reviews"), token)
            .contentType(MediaType.APPLICATION_JSON).content(body(rating, content)));
    }

    private ResultActions report(String token, long reviewId, String json) throws Exception {
        var b = auth(post("/api/v1/reviews/" + reviewId + "/report"), token);
        if (json != null) b.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(b);
    }

    private static long id(ResultActions r) throws Exception {
        return ((Number) JsonPath.read(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id"))
            .longValue();
    }
}
