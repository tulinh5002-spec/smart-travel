package vn.smarttravel.itinerary.web;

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
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;
import vn.smarttravel.auth.repo.UserRepository;
import vn.smarttravel.auth.service.TokenService;
import vn.smarttravel.itinerary.service.SavedItineraryService;
import vn.smarttravel.place.seed.SeedService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
@AutoConfigureMockMvc
@SuppressWarnings("unchecked")
class SavedItineraryControllerIT {

    @Autowired MockMvc mvc;
    @Autowired SeedService seed;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired UserRepository users;
    @Autowired TokenService tokens;
    @Autowired TransactionTemplate tx;

    private static int ipCounter;
    private String ip;

    @BeforeEach
    void load() {
        seed.load();
        ip = "10.1.0." + (++ipCounter);
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM app_user WHERE email LIKE 'it-%'").update(); // cascade itinerary
        jdbc.sql("DELETE FROM place").update();
        jdbc.sql("DELETE FROM area").update();
        jdbc.sql("DELETE FROM tag").update();
    }

    // ---------- lưu + đọc ----------

    @Test
    void savesGeneratedPlanAndReadsItBack() throws Exception {
        String alice = user("Alice");
        Map<String, Object> plan = generated(15_000_000);

        String created = save(alice, "  Đà Nẵng 3N2Đ  ", toRecompute(plan))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").isNumber())
            .andExpect(jsonPath("$.title").value("Đà Nẵng 3N2Đ"))
            .andExpect(jsonPath("$.mode").value("AI"))
            .andExpect(jsonPath("$.version").value(0))
            .andExpect(jsonPath("$.shareToken").doesNotExist())
            .andExpect(jsonPath("$.createdAt").isString())
            .andExpect(jsonPath("$.days", hasSize(3)))
            .andExpect(jsonPath("$.request.lodging.mode").value("PLACE"))
            .andExpect(jsonPath("$.hotel.lat").isNumber())
            .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();

        // Lưu = tính lại trên đúng thứ tự engine đã xếp → cùng tổng tiền, cùng giờ, cùng địa điểm
        Map<String, Object> saved = json.readValue(created, Map.class);
        assertThat(saved.get("totals")).isEqualTo(plan.get("totals"));
        assertThat(itemsOf(saved)).isEqualTo(itemsOf(plan));
        assertThat(titlesOf(saved)).isEqualTo(titlesOf(plan));

        String read = mvc.perform(auth(get("/api/v1/itineraries/" + id), alice))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(json.readValue(read, Map.class)).isEqualTo(saved);

        long grand = ((Number) ((Map<String, Object>) plan.get("totals")).get("grand")).longValue();
        mvc.perform(auth(get("/api/v1/itineraries"), alice))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].id").value(id))
            .andExpect(jsonPath("$[0].title").value("Đà Nẵng 3N2Đ"))
            .andExpect(jsonPath("$[0].mode").value("AI"))
            .andExpect(jsonPath("$[0].startDate").value("2026-12-01"))
            .andExpect(jsonPath("$[0].days").value(3))
            .andExpect(jsonPath("$[0].grand").value(grand))
            .andExpect(jsonPath("$[0].shared").value(false))
            .andExpect(jsonPath("$[0].updatedAt").isString());
    }

    @Test
    void listCoverIsFirstVisitImageAndNewestFirst() throws Exception {
        String alice = user("Alice");
        Map<String, Object> plan = generated(15_000_000);
        long first = id(save(alice, "Chuyến 1", toRecompute(plan)));
        long second = id(save(alice, "Chuyến 2", toRecompute(plan)));
        String firstImage = null;
        for (Map<String, Object> day : (List<Map<String, Object>>) plan.get("days")) {
            for (Map<String, Object> it : (List<Map<String, Object>>) day.get("items")) {
                Map<String, Object> place = (Map<String, Object>) it.get("place");
                if (firstImage == null && "VISIT".equals(it.get("type")) && place.get("imageUrl") != null) {
                    firstImage = (String) place.get("imageUrl");
                }
            }
        }
        assertThat(firstImage).as("seed có điểm tham quan có ảnh").isNotNull();
        mvc.perform(auth(get("/api/v1/itineraries"), alice))
            .andExpect(jsonPath("$[0].id").value(second))
            .andExpect(jsonPath("$[1].id").value(first))
            .andExpect(jsonPath("$[0].coverImageUrl").value(firstImage));
    }

    @Test
    void numbersComeFromServerNotFromClient() throws Exception {
        String alice = user("Alice");
        Map<String, Object> plan = generated(15_000_000);
        Map<String, Object> body = toRecompute(plan);
        // Trường lạ / con số client tự điền bị bỏ qua: server tính lại từ thứ tự + địa điểm
        body.put("totals", Map.of("grand", 1));
        Map<String, Object> firstItem = ((List<Map<String, Object>>) ((List<Map<String, Object>>) body.get("days"))
            .get(0).get("items")).get(0);
        firstItem.put("estCostVnd", 1);
        firstItem.put("end", "23:59");
        String created = save(alice, "Thử", body).andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        assertThat(json.readValue(created, Map.class).get("totals")).isEqualTo(plan.get("totals"));
    }

    @Test
    void manualPlanIsSavedAsManual() throws Exception {
        String alice = user("Alice");
        Map<String, Object> request = request(0);
        request.put("mode", "MANUAL");
        request.remove("budgetVnd");
        request.put("days", 1);
        request.put("lodging", Map.of("mode", "NONE"));
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "VISIT");
        item.put("slot", "MORNING");
        item.put("placeId", placeId("ba-na-hills"));
        Map<String, Object> body = Map.of("request", request,
            "days", List.of(Map.of("dayIndex", 1, "items", List.of(item))));
        save(alice, "Tự lập", body)
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.mode").value("MANUAL"))
            .andExpect(jsonPath("$.budgetVnd").doesNotExist())
            .andExpect(jsonPath("$.days[0].zone").doesNotExist())
            .andExpect(jsonPath("$.days[0].items[0].place.slug").value("ba-na-hills"));
        mvc.perform(auth(get("/api/v1/itineraries"), alice)).andExpect(jsonPath("$[0].mode").value("MANUAL"));
    }

    // ---------- quyền ----------

    @Test
    void requiresLogin() throws Exception {
        Map<String, Object> body = toRecompute(generated(15_000_000));
        mvc.perform(post("/api/v1/itineraries").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("title", "x", "plan", body))))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/itineraries")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/itineraries/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void otherUsersItineraryIsNotFound() throws Exception {
        String alice = user("Alice");
        String bob = user("Bob");
        long id = id(save(alice, "Của Alice", toRecompute(generated(15_000_000))));
        mvc.perform(auth(get("/api/v1/itineraries/" + id), bob))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(auth(get("/api/v1/itineraries/" + (id + 1000)), alice))
            .andExpect(status().isNotFound());
        mvc.perform(auth(get("/api/v1/itineraries"), bob)).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(auth(get("/api/v1/itineraries/abc"), alice)).andExpect(status().isBadRequest());
    }

    @Test
    void deletedUserWithValidTokenGets401NotServerError() throws Exception {
        String ghost = user("Ghost");
        Map<String, Object> body = toRecompute(generated(15_000_000));
        jdbc.sql("DELETE FROM app_user WHERE display_name = 'Ghost' AND email LIKE 'it-%'").update();
        save(ghost, "Ma", body)
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void readsRowsSavedBeforePlaceCardGainedNumericFields() throws Exception {
        String alice = user("Alice");
        long id = id(save(alice, "Cũ", toRecompute(generated(15_000_000))));
        // Giả lập dòng lưu trước khi PlaceCard có lat/lng: xoá trường số khỏi jsonb
        jdbc.sql("UPDATE itinerary SET plan = plan #- '{hotel,lat}' #- '{hotel,lng}' WHERE id = :id")
            .param("id", id).update();
        mvc.perform(auth(get("/api/v1/itineraries/" + id), alice))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.hotel.name").isString())
            .andExpect(jsonPath("$.hotel.lat").value(0.0));
    }

    // ---------- kiểm tra dữ liệu ----------

    @Test
    void validatesTitleAndPlan() throws Exception {
        String alice = user("Alice");
        Map<String, Object> body = toRecompute(generated(15_000_000));
        save(alice, "   ", body).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("title"));
        save(alice, "a".repeat(101), body).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("title"));
        save(alice, "a\u0007b", body).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("title"));
        save(alice, "a".repeat(100), body).andExpect(status().isCreated());

        mvc.perform(auth(post("/api/v1/itineraries"), alice).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"x\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("plan"));
        // Lỗi recompute giữ nguyên (lộ trình nhiều ngày phải gửi khách sạn cụ thể)
        Map<String, Object> auto = new LinkedHashMap<>(body);
        Map<String, Object> req = new LinkedHashMap<>((Map<String, Object>) body.get("request"));
        req.put("lodging", Map.of("mode", "AUTO"));
        auto.put("request", req);
        save(alice, "x", auto).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("lodging.mode"));
    }

    @Test
    void limitsItinerariesPerUser() throws Exception {
        String alice = user("Alice");
        long aliceId = jdbc.sql("SELECT id FROM app_user WHERE display_name = 'Alice' AND email LIKE 'it-%'")
            .query(Long.class).single();
        for (int i = 0; i < SavedItineraryService.MAX_PER_USER; i++) {
            jdbc.sql("INSERT INTO itinerary (user_id, title, start_date, days, budget_vnd, plan) "
                    + "VALUES (:u, 'x', DATE '2026-12-01', 1, 0, '{}'::jsonb)")
                .param("u", aliceId).update();
        }
        save(alice, "Thừa", toRecompute(generated(15_000_000)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("LIST_FULL"));
        String bob = user("Bob");
        save(bob, "Của Bob", toRecompute(generated(15_000_000))).andExpect(status().isCreated());
    }

    @Test
    void concurrentSavesStopAtLimit() throws Exception {
        String alice = user("Alice");
        long aliceId = userId("Alice");
        for (int i = 0; i < SavedItineraryService.MAX_PER_USER - 1; i++) {
            jdbc.sql("INSERT INTO itinerary (user_id, title, start_date, days, budget_vnd, plan) "
                    + "VALUES (:u, 'x', DATE '2026-12-01', 1, 0, '{}'::jsonb)")
                .param("u", aliceId).update();
        }
        Map<String, Object> body = toRecompute(generated(15_000_000));
        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            calls.add(() -> save(alice, "Song song", body).andReturn().getResponse().getStatus());
        }
        List<Integer> statuses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            for (Future<Integer> f : pool.invokeAll(calls)) statuses.add(f.get());
        }
        assertThat(statuses).filteredOn(st -> st == 201).hasSize(1);
        assertThat(statuses).filteredOn(st -> st == 409).hasSize(7);
        assertThat(jdbc.sql("SELECT count(*) FROM itinerary WHERE user_id = :u").param("u", aliceId)
            .query(Long.class).single()).isEqualTo(SavedItineraryService.MAX_PER_USER);
    }

    // ---------- sửa (PUT) ----------

    @Test
    void updateRecomputesAndBumpsVersion() throws Exception {
        String alice = user("Alice");
        Map<String, Object> saved = json.readValue(body(save(alice, "Gốc", toRecompute(generated(15_000_000)))), Map.class);
        long id = ((Number) saved.get("id")).longValue();

        // Bỏ mục tham quan đầu tiên của ngày 1, điền con số bừa: server tính lại
        Map<String, Object> edit = toRecompute(saved);
        List<Map<String, Object>> day1 = items(edit, 0);
        int before = day1.size();
        int visit = indexOfType(day1, "VISIT");
        long removedPlace = ((Number) day1.get(visit).get("placeId")).longValue();
        day1.remove(visit);
        day1.get(0).put("estCostVnd", 1);
        Map<String, Object> after = json.readValue(body(update(alice, id, "  Đã sửa  ", edit, 0)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(id))
            .andExpect(jsonPath("$.title").value("Đã sửa"))
            .andExpect(jsonPath("$.version").value(1))
            .andExpect(jsonPath("$.days[0].items", hasSize(before - 1)))), Map.class);
        assertThat(placeIds(after)).doesNotContain(removedPlace);
        assertThat(after.get("updatedAt")).isNotEqualTo(saved.get("updatedAt"));
        // Tổng = đúng như recompute công khai trả cho cùng thứ tự
        String direct = body(mvc.perform(post("/api/v1/itineraries/recompute").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(edit))).andExpect(status().isOk()));
        assertThat(after.get("totals")).isEqualTo(json.readValue(direct, Map.class).get("totals"));
        assertThat(after.get("totals")).isNotEqualTo(saved.get("totals"));

        String read = body(mvc.perform(auth(get("/api/v1/itineraries/" + id), alice)).andExpect(status().isOk()));
        assertThat(json.readValue(read, Map.class)).isEqualTo(after);
        mvc.perform(auth(get("/api/v1/itineraries"), alice)).andExpect(jsonPath("$[0].title").value("Đã sửa"));
    }

    @Test
    void updateWithStaleVersionConflictsAndKeepsContent() throws Exception {
        String alice = user("Alice");
        String bob = user("Bob");
        Map<String, Object> plan = generated(15_000_000);
        long id = id(save(alice, "Gốc", toRecompute(plan)));
        update(alice, id, "Tab 1", toRecompute(plan), 0).andExpect(status().isOk());
        update(alice, id, "Tab 2", toRecompute(plan), 0)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
        mvc.perform(auth(get("/api/v1/itineraries/" + id), alice))
            .andExpect(jsonPath("$.title").value("Tab 1"))
            .andExpect(jsonPath("$.version").value(1));
        update(bob, id, "Bob", toRecompute(plan), 1).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        update(alice, id + 1000, "x", toRecompute(plan), 0).andExpect(status().isNotFound());
        // Kiểm dữ liệu như khi lưu
        update(alice, id, "a".repeat(101), toRecompute(plan), 1).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("title"));
        mvc.perform(auth(put("/api/v1/itineraries/" + id), alice).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("title", "x", "plan", toRecompute(plan)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("version"));
    }

    // ---------- đổi tên (PATCH) ----------

    @Test
    void renameChecksVersionAndTitle() throws Exception {
        String alice = user("Alice");
        String bob = user("Bob");
        long id = id(save(alice, "Gốc", toRecompute(generated(15_000_000))));
        rename(alice, id, "  " + "a".repeat(99) + "  ", 0)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("a".repeat(99)))
            .andExpect(jsonPath("$.version").value(1));
        rename(alice, id, "Cũ", 0).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
        rename(bob, id, "Bob", 1).andExpect(status().isNotFound());
        for (String bad : List.of("a".repeat(101), "a\u202Eb", "a\u2028b", "a\uFEFFb", "a\u0000b", "   ")) {
            rename(alice, id, bad, 1).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("title"));
        }
        // Emoji ghép (ZWJ) và cờ có ký tự tag vẫn hợp lệ
        String family = "Gia đình \uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67 \uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC7F";
        rename(alice, id, family, 1).andExpect(status().isOk()).andExpect(jsonPath("$.title").value(family));
        mvc.perform(auth(get("/api/v1/itineraries/" + id), alice)).andExpect(jsonPath("$.version").value(2));
    }

    // ---------- xoá, nhân bản ----------

    @Test
    void deleteOnlyOwn() throws Exception {
        String alice = user("Alice");
        String bob = user("Bob");
        long id = id(save(alice, "Xoá", toRecompute(generated(15_000_000))));
        mvc.perform(auth(delete("/api/v1/itineraries/" + id), bob)).andExpect(status().isNotFound());
        mvc.perform(auth(delete("/api/v1/itineraries/" + id), alice)).andExpect(status().isNoContent());
        mvc.perform(auth(get("/api/v1/itineraries/" + id), alice)).andExpect(status().isNotFound());
        mvc.perform(auth(delete("/api/v1/itineraries/" + id), alice)).andExpect(status().isNotFound());
    }

    @Test
    void duplicateCopiesContentWithoutShareLink() throws Exception {
        String alice = user("Alice");
        String bob = user("Bob");
        Map<String, Object> source = json.readValue(body(save(alice, "Đà Nẵng", toRecompute(generated(15_000_000)))), Map.class);
        long id = ((Number) source.get("id")).longValue();
        mvc.perform(auth(post("/api/v1/itineraries/" + id + "/share"), alice)).andExpect(status().isOk());

        Map<String, Object> copy = json.readValue(body(mvc.perform(auth(post("/api/v1/itineraries/" + id + "/duplicate"), alice))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.title").value("Đà Nẵng (bản sao)"))
            .andExpect(jsonPath("$.version").value(0))
            .andExpect(jsonPath("$.shareToken").doesNotExist())), Map.class);
        assertThat(copy.get("id")).isNotEqualTo(source.get("id"));
        assertThat(copy.get("days")).isEqualTo(source.get("days"));
        assertThat(copy.get("totals")).isEqualTo(source.get("totals"));
        assertThat(copy.get("request")).isEqualTo(source.get("request"));

        // Tên dài: cắt tên gốc để cả tên ≤ 100, không cắt đôi emoji
        String longTitle = "a".repeat(89) + "\uD83D\uDE00" + "b".repeat(9);
        rename(alice, id, longTitle, 0).andExpect(status().isOk());
        mvc.perform(auth(post("/api/v1/itineraries/" + id + "/duplicate"), alice))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.title").value("a".repeat(89) + " (bản sao)"));
        mvc.perform(auth(post("/api/v1/itineraries/" + id + "/duplicate"), bob)).andExpect(status().isNotFound());
    }

    @Test
    void duplicateCountsTowardLimit() throws Exception {
        String alice = user("Alice");
        long id = id(save(alice, "Gốc", toRecompute(generated(15_000_000))));
        long aliceId = userId("Alice");
        for (int i = 1; i < SavedItineraryService.MAX_PER_USER; i++) {
            jdbc.sql("INSERT INTO itinerary (user_id, title, start_date, days, budget_vnd, plan) "
                    + "VALUES (:u, 'x', DATE '2026-12-01', 1, 0, '{}'::jsonb)")
                .param("u", aliceId).update();
        }
        mvc.perform(auth(post("/api/v1/itineraries/" + id + "/duplicate"), alice))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("LIST_FULL"));
    }

    // ---------- chia sẻ ----------

    @Test
    void shareLinkIsReadOnlyPublicAndCanBeTurnedOff() throws Exception {
        String alice = user("Alice");
        String bob = user("Bob");
        Map<String, Object> body = toRecompute(generated(15_000_000));
        Map<String, Object> req = new LinkedHashMap<>((Map<String, Object>) body.get("request"));
        req.put("origin", "Nhà riêng 12 Trần Phú");
        req.put("notes", "Ghi chú riêng");
        body.put("request", req);
        Map<String, Object> saved = json.readValue(body(save(alice, "Chia sẻ", body)), Map.class);
        long id = ((Number) saved.get("id")).longValue();

        mvc.perform(auth(post("/api/v1/itineraries/" + id + "/share"), bob)).andExpect(status().isNotFound());
        String token = JsonPath.read(body(mvc.perform(auth(post("/api/v1/itineraries/" + id + "/share"), alice))
            .andExpect(status().isOk())), "$.shareToken");
        assertThat(token).matches("[A-Za-z0-9_-]{32}");
        // Bật lại khi đang bật: giữ link cũ; không đổi version
        mvc.perform(auth(post("/api/v1/itineraries/" + id + "/share"), alice))
            .andExpect(jsonPath("$.shareToken").value(token));
        mvc.perform(auth(get("/api/v1/itineraries/" + id), alice))
            .andExpect(jsonPath("$.shareToken").value(token))
            .andExpect(jsonPath("$.version").value(0));
        mvc.perform(auth(get("/api/v1/itineraries"), alice)).andExpect(jsonPath("$[0].shared").value(true));

        // Không cần đăng nhập; không có trường riêng tư
        Map<String, Object> pub = json.readValue(body(mvc.perform(get("/api/v1/public/itineraries/" + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("Chia sẻ"))
            .andExpect(jsonPath("$.mode").value("AI"))
            .andExpect(jsonPath("$.updatedAt").isString())
            .andExpect(jsonPath("$.id").doesNotExist())
            .andExpect(jsonPath("$.version").doesNotExist())
            .andExpect(jsonPath("$.shareToken").doesNotExist())
            .andExpect(jsonPath("$.createdAt").doesNotExist())
            .andExpect(jsonPath("$.request.origin").doesNotExist())
            .andExpect(jsonPath("$.request.notes").doesNotExist())
            .andExpect(jsonPath("$.request.adults").value(2))), Map.class);
        assertThat(pub.get("days")).isEqualTo(saved.get("days"));
        assertThat(pub.get("totals")).isEqualTo(saved.get("totals"));
        mvc.perform(auth(get("/api/v1/public/itineraries/" + token), bob)).andExpect(status().isOk());

        mvc.perform(auth(delete("/api/v1/itineraries/" + id + "/share"), bob)).andExpect(status().isNotFound());
        mvc.perform(auth(delete("/api/v1/itineraries/" + id + "/share"), alice)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/public/itineraries/" + token))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(auth(get("/api/v1/itineraries"), alice)).andExpect(jsonPath("$[0].shared").value(false));
        // Bật lại sau khi tắt: link mới, link cũ vẫn không dùng được
        String again = JsonPath.read(body(mvc.perform(auth(post("/api/v1/itineraries/" + id + "/share"), alice))), "$.shareToken");
        assertThat(again).isNotEqualTo(token);
        mvc.perform(get("/api/v1/public/itineraries/" + token)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/public/itineraries/" + again)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/public/itineraries/" + "a".repeat(41))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/public/itineraries/a.b")).andExpect(status().isNotFound());
    }

    @Test
    void copyFromShareLinkNeedsLogin() throws Exception {
        String alice = user("Alice");
        String bob = user("Bob");
        Map<String, Object> body = toRecompute(generated(15_000_000));
        Map<String, Object> req = new LinkedHashMap<>((Map<String, Object>) body.get("request"));
        req.put("origin", "Nhà riêng 12 Trần Phú");
        req.put("notes", "Ghi chú riêng");
        body.put("request", req);
        Map<String, Object> saved = json.readValue(body(save(alice, "Của Alice", body)), Map.class);
        long id = ((Number) saved.get("id")).longValue();
        String token = JsonPath.read(body(mvc.perform(auth(post("/api/v1/itineraries/" + id + "/share"), alice))), "$.shareToken");

        mvc.perform(post("/api/v1/public/itineraries/" + token + "/copy")).andExpect(status().isUnauthorized());
        Map<String, Object> copy = json.readValue(body(mvc.perform(auth(post("/api/v1/public/itineraries/" + token + "/copy"), bob))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.title").value("Của Alice"))
            .andExpect(jsonPath("$.version").value(0))
            .andExpect(jsonPath("$.shareToken").doesNotExist())), Map.class);
        assertThat(copy.get("days")).isEqualTo(saved.get("days"));
        long copyId = ((Number) copy.get("id")).longValue();
        assertThat(copy.get("totals")).isEqualTo(saved.get("totals"));
        // Nơi xuất phát / ghi chú của Alice không đi theo bản sao (trang công khai cũng đã bỏ)
        mvc.perform(auth(get("/api/v1/itineraries/" + copyId), bob)).andExpect(status().isOk())
            .andExpect(jsonPath("$.request.origin").doesNotExist())
            .andExpect(jsonPath("$.request.notes").doesNotExist())
            .andExpect(jsonPath("$.request.days").value(((Map<?, ?>) saved.get("request")).get("days")));
        mvc.perform(auth(get("/api/v1/itineraries/" + copyId), alice)).andExpect(status().isNotFound());

        mvc.perform(auth(delete("/api/v1/itineraries/" + id + "/share"), alice)).andExpect(status().isNoContent());
        mvc.perform(auth(post("/api/v1/public/itineraries/" + token + "/copy"), bob)).andExpect(status().isNotFound());
    }

    /**
     * Tắt chia sẻ / xoá chạy xen giữa lúc người khác sao chép: bản sao phải chờ (khoá FOR SHARE dòng nguồn) rồi ra 404,
     * không tạo bản sao từ link vừa tắt hay lộ trình vừa xoá (trước: 201, hoặc 500 khi nguồn đã bị xoá).
     */
    @Test
    void copyWaitsForConcurrentUnshareAndDelete() throws Exception {
        String alice = user("Alice");
        String bob = user("Bob");
        long aliceId = userId("Alice");
        long bobId = userId("Bob");
        Map<String, Object> body = toRecompute(generated(15_000_000));
        long shared = id(save(alice, "Chia sẻ", body));
        String token = JsonPath.read(body(mvc.perform(auth(post("/api/v1/itineraries/" + shared + "/share"), alice))),
            "$.shareToken");
        long own = id(save(bob, "Của Bob", body));

        int unshareStatus = whileHolding(
            "UPDATE itinerary SET share_token = NULL WHERE id = " + shared,
            () -> mvc.perform(auth(post("/api/v1/public/itineraries/" + token + "/copy"), bob)).andReturn().getResponse().getStatus());
        assertThat(unshareStatus).isEqualTo(404);

        int deleteStatus = whileHolding(
            "DELETE FROM itinerary WHERE id = " + own,
            () -> mvc.perform(auth(post("/api/v1/itineraries/" + own + "/duplicate"), bob)).andReturn().getResponse().getStatus());
        assertThat(deleteStatus).isEqualTo(404);

        assertThat(jdbc.sql("SELECT count(*) FROM itinerary WHERE user_id = :u").param("u", bobId)
            .query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM itinerary WHERE user_id = :u").param("u", aliceId)
            .query(Long.class).single()).isEqualTo(1);
    }

    /** Chạy {@code sql} trong một transaction, gọi {@code call} ở luồng khác khi transaction còn mở, rồi commit. */
    private int whileHolding(String sql, Callable<Integer> call) throws Exception {
        CountDownLatch written = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<?> holder = pool.submit(() -> tx.executeWithoutResult(st -> {
                jdbc.sql(sql).update();
                written.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertThat(written.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> result = pool.submit(call);
            Thread.sleep(500); // để request kịp tới chỗ đọc dòng nguồn
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
            return result.get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void editEndpointsRequireLogin() throws Exception {
        mvc.perform(put("/api/v1/itineraries/1").contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/v1/itineraries/1").contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/v1/itineraries/1")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/itineraries/1/duplicate")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/itineraries/1/share")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/v1/itineraries/1/share")).andExpect(status().isUnauthorized());
    }

    // ---------- tiện ích ----------

    private String user(String name) {
        var u = users.insert("it-" + UUID.randomUUID() + "@example.com", "x", name, "USER");
        return tokens.issueAccessToken(u);
    }

    private long userId(String name) {
        return jdbc.sql("SELECT id FROM app_user WHERE display_name = :n AND email LIKE 'it-%'").param("n", name)
            .query(Long.class).single();
    }

    private static String body(ResultActions r) throws Exception {
        return r.andReturn().getResponse().getContentAsString();
    }

    private ResultActions update(String token, long id, String title, Map<String, Object> plan, int version)
        throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("plan", plan);
        body.put("version", version);
        return mvc.perform(auth(put("/api/v1/itineraries/" + id), token).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)));
    }

    private ResultActions rename(String token, long id, String title, int version) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("version", version);
        return mvc.perform(auth(patch("/api/v1/itineraries/" + id), token).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)));
    }

    private static List<Map<String, Object>> items(Map<String, Object> recomputeBody, int day) {
        return (List<Map<String, Object>>) ((List<Map<String, Object>>) recomputeBody.get("days")).get(day).get("items");
    }

    private static int indexOfType(List<Map<String, Object>> items, String type) {
        for (int i = 0; i < items.size(); i++) if (type.equals(items.get(i).get("type"))) return i;
        throw new AssertionError("không có mục " + type);
    }

    private static List<Long> placeIds(Map<String, Object> plan) {
        List<Long> out = new ArrayList<>();
        for (Map<String, Object> d : (List<Map<String, Object>>) plan.get("days")) {
            for (Map<String, Object> it : (List<Map<String, Object>>) d.get("items")) {
                Map<String, Object> place = (Map<String, Object>) it.get("place");
                if (place != null) out.add(((Number) place.get("id")).longValue());
            }
        }
        return out;
    }

    private long placeId(String slug) {
        return jdbc.sql("SELECT id FROM place WHERE slug = :s").param("s", slug).query(Long.class).single();
    }

    private static MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder b, String token) {
        return b.header("Authorization", "Bearer " + token);
    }

    private ResultActions save(String token, String title, Map<String, Object> plan) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("plan", plan);
        return mvc.perform(auth(post("/api/v1/itineraries"), token).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)));
    }

    private static long id(ResultActions r) throws Exception {
        return ((Number) JsonPath.read(r.andExpect(status().isCreated()).andReturn().getResponse()
            .getContentAsString(), "$.id")).longValue();
    }

    private Map<String, Object> request(long budget) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("mode", "AI");
        r.put("startDate", "2026-12-01");
        r.put("days", 3);
        r.put("adults", 2);
        r.put("children", 0);
        r.put("budgetVnd", budget);
        r.put("spendLevel", "STANDARD");
        r.put("interests", List.of("bien", "van-hoa"));
        r.put("pace", "NORMAL");
        r.put("transport", "MOTORBIKE");
        r.put("lodging", Map.of("mode", "AUTO"));
        r.put("mustInclude", List.of());
        r.put("exclude", List.of());
        return r;
    }

    private Map<String, Object> generated(long budget) throws Exception {
        String body = mvc.perform(post("/api/v1/itineraries/generate").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request(budget))).with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                }))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readValue(body, Map.class);
    }

    /** TripPlan → body recompute, như FE làm (`toRecomputeBody`). */
    static Map<String, Object> toRecompute(Map<String, Object> plan) {
        List<Map<String, Object>> days = new ArrayList<>();
        for (Map<String, Object> d : (List<Map<String, Object>>) plan.get("days")) {
            List<Map<String, Object>> items = new ArrayList<>();
            for (Map<String, Object> it : (List<Map<String, Object>>) d.get("items")) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("type", it.get("type"));
                m.put("slot", it.get("slot"));
                Map<String, Object> place = (Map<String, Object>) it.get("place");
                if (place != null) m.put("placeId", place.get("id"));
                m.put("start", it.get("start"));
                m.put("startLocked", it.get("startLocked"));
                m.put("durationMinutes", it.get("durationMinutes"));
                for (String k : List.of("title", "address", "userCostVnd", "costPerPerson", "note")) {
                    if (it.get(k) != null) m.put(k, it.get(k));
                }
                items.add(m);
            }
            Map<String, Object> day = new LinkedHashMap<>();
            day.put("dayIndex", d.get("dayIndex"));
            day.put("zone", d.get("zone"));
            day.put("items", items);
            days.add(day);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("request", plan.get("request"));
        body.put("days", days);
        return body;
    }

    private static List<Object> itemsOf(Map<String, Object> plan) {
        List<Object> out = new ArrayList<>();
        for (Map<String, Object> d : (List<Map<String, Object>>) plan.get("days")) out.add(d.get("items"));
        return out;
    }

    private static List<Object> titlesOf(Map<String, Object> plan) {
        List<Object> out = new ArrayList<>();
        for (Map<String, Object> d : (List<Map<String, Object>>) plan.get("days")) out.add(d.get("title") + "/" + d.get("zone"));
        return out;
    }
}
