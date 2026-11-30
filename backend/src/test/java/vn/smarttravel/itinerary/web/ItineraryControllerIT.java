package vn.smarttravel.itinerary.web;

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
import tools.jackson.databind.json.JsonMapper;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;
import vn.smarttravel.place.seed.SeedService;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
@AutoConfigureMockMvc
class ItineraryControllerIT {

    @Autowired MockMvc mvc;
    @Autowired SeedService seed;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;

    private static int ipCounter;
    /** Mỗi test một IP riêng để rate limit (in-memory, dùng chung context) không ảnh hưởng nhau. */
    private String ip;

    @BeforeEach
    void load() {
        seed.load();
        ip = "10.0.0." + (++ipCounter);
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM place").update();
        jdbc.sql("DELETE FROM area").update();
        jdbc.sql("DELETE FROM tag").update();
    }

    private Map<String, Object> request(long budget) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("mode", "AI");
        r.put("startDate", "2026-12-01");
        r.put("days", 3);
        r.put("adults", 2);
        r.put("children", 0);
        r.put("origin", "Hà Nội");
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

    private ResultActions generate(Object body) throws Exception {
        return mvc.perform(post("/api/v1/itineraries/generate").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)).with(r -> {
                r.setRemoteAddr(ip);
                return r;
            }));
    }

    @Test
    void generatesThreeDayPlanWithoutLoginAndUnderOneSecond() throws Exception {
        generate(request(15_000_000)).andExpect(status().isOk()); // làm nóng JIT/cache truy vấn
        long t0 = System.nanoTime();
        String body = generate(request(15_000_000))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.request.origin").value("Hà Nội"))
            .andExpect(jsonPath("$.days", hasSize(3)))
            .andExpect(jsonPath("$.days[0].dayIndex").value(1))
            .andExpect(jsonPath("$.days[0].date").value("2026-12-01"))
            .andExpect(jsonPath("$.days[0].title").isString())
            .andExpect(jsonPath("$.days[0].items[0].start", matchesPattern("\\d{2}:\\d{2}")))
            .andExpect(jsonPath("$.hotel.category").value("HOTEL"))
            .andExpect(jsonPath("$.budgetVnd").value(15_000_000))
            .andReturn().getResponse().getContentAsString();
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertThat(ms).as("PRD US4.1: dưới 1 giây").isLessThan(1000);

        Map<String, Object> plan = json.readValue(body, Map.class);
        Map<String, Number> totals = (Map<String, Number>) plan.get("totals");
        long sum = totals.get("lodging").longValue() + totals.get("meals").longValue() + totals.get("tickets").longValue()
            + totals.get("transport").longValue() + totals.get("other").longValue();
        assertThat(totals.get("grand").longValue()).isEqualTo(sum);
        List<Map<String, Object>> warnings = (List<Map<String, Object>>) plan.get("warnings");
        if (totals.get("grand").longValue() > 15_000_000) {
            assertThat(warnings).extracting(w -> w.get("code")).contains("OVER_BUDGET");
        }
        // Mỗi điểm tham quan xuất hiện tối đa 1 lần, có thẻ địa điểm đầy đủ
        Set<Object> visits = new HashSet<>();
        for (Map<String, Object> day : (List<Map<String, Object>>) plan.get("days")) {
            for (Map<String, Object> item : (List<Map<String, Object>>) day.get("items")) {
                if ("VISIT".equals(item.get("type"))) {
                    Map<String, Object> place = (Map<String, Object>) item.get("place");
                    assertThat(place.get("name")).isNotNull();
                    assertThat(visits.add(place.get("id"))).isTrue();
                }
            }
        }
        assertThat(visits).isNotEmpty();
    }

    @Test
    void lowBudgetIs422WithMinimum() throws Exception {
        generate(request(500_000))
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.code").value("BUDGET_TOO_LOW"))
            .andExpect(jsonPath("$.minBudgetVnd").isNumber());
    }

    @Test
    void shapeAndEngineValidationAre400WithField() throws Exception {
        Map<String, Object> tooLong = request(5_000_000);
        tooLong.put("days", 6);
        generate(tooLong).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.errors[0].field").value("days"));

        Map<String, Object> noInterest = request(5_000_000);
        noInterest.put("interests", List.of());
        generate(noInterest).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("interests"));

        Map<String, Object> manual = request(5_000_000);
        manual.put("mode", "MANUAL");
        generate(manual).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("mode"));

        Map<String, Object> fractional = request(5_000_000);
        fractional.put("adults", 2.5);
        generate(fractional).andExpect(status().isBadRequest());
    }

    @Test
    void generateIsRateLimitedPerIp() throws Exception {
        Map<String, Object> low = request(500_000); // 422 nhanh, vẫn tính lượt
        for (int i = 0; i < 30; i++) {
            generate(low).andExpect(status().isUnprocessableContent());
        }
        generate(low).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    /**
     * Recompute trên đúng lộ trình vừa sinh, gửi lại nguyên `plan.request` và `zone` của từng ngày: phải ra cùng giờ,
     * cùng tổng tiền (gồm tiền khách sạn) và giữ tên ngày.
     */
    @Test
    void recomputeOfGeneratedPlanKeepsTimesAndTotals() throws Exception {
        Map<String, Object> plan = json.readValue(
            generate(request(15_000_000)).andReturn().getResponse().getContentAsString(), Map.class);

        Map<String, Object> req = (Map<String, Object>) plan.get("request");
        Object hotelId = ((Map<String, Object>) plan.get("hotel")).get("id");
        assertThat(req.get("lodging")).isEqualTo(Map.of("mode", "PLACE", "placeId", hotelId));
        assertThat(((Map<String, Number>) plan.get("totals")).get("lodging").longValue()).isPositive();
        List<Map<String, Object>> days = new ArrayList<>();
        for (Map<String, Object> day : (List<Map<String, Object>>) plan.get("days")) {
            List<Map<String, Object>> items = new ArrayList<>();
            for (Map<String, Object> it : (List<Map<String, Object>>) day.get("items")) {
                Map<String, Object> in = new LinkedHashMap<>();
                in.put("type", it.get("type"));
                in.put("slot", it.get("slot"));
                Map<String, Object> place = (Map<String, Object>) it.get("place");
                if (place != null) in.put("placeId", place.get("id"));
                in.put("durationMinutes", it.get("durationMinutes"));
                if (it.get("title") != null) in.put("title", it.get("title"));
                items.add(in);
            }
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("dayIndex", day.get("dayIndex"));
            d.put("items", items);
            d.put("zone", day.get("zone"));
            days.add(d);
        }
        // Ghi chú / địa chỉ người dùng nhập được trả lại đúng mục
        ((List<Map<String, Object>>) days.getFirst().get("items")).getFirst().put("note", "nhớ mang mũ");

        String out = mvc.perform(post("/api/v1/itineraries/recompute").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("request", req, "days", days))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.days[0].items[0].note").value("nhớ mang mũ"))
            .andReturn().getResponse().getContentAsString();
        Map<String, Object> again = json.readValue(out, Map.class);

        assertThat(again.get("totals")).isEqualTo(plan.get("totals"));
        assertThat(((List<Map<String, Object>>) again.get("days"))).extracting(d -> d.get("zone") + "|" + d.get("title"))
            .isEqualTo(((List<Map<String, Object>>) plan.get("days")).stream()
                .map(d -> d.get("zone") + "|" + d.get("title")).toList());
        List<Map<String, Object>> d0 = (List<Map<String, Object>>) plan.get("days");
        List<Map<String, Object>> d1 = (List<Map<String, Object>>) again.get("days");
        for (int i = 0; i < d0.size(); i++) {
            List<Map<String, Object>> a = (List<Map<String, Object>>) d0.get(i).get("items");
            List<Map<String, Object>> b = (List<Map<String, Object>>) d1.get(i).get("items");
            assertThat(b).extracting(x -> x.get("start") + "-" + x.get("end"))
                .isEqualTo(a.stream().map(x -> x.get("start") + "-" + x.get("end")).toList());
        }
    }

    @Test
    void recomputeRejectsFreeItemWithoutTitle() throws Exception {
        Map<String, Object> req = request(5_000_000);
        req.put("days", 1);
        Map<String, Object> free = new LinkedHashMap<>();
        free.put("type", "FREE");
        free.put("slot", "MORNING");
        mvc.perform(post("/api/v1/itineraries/recompute").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("request", req,
                    "days", List.of(Map.of("dayIndex", 1, "items", List.of(free)))))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("days.items.title"));
    }

    private ResultActions recompute(Object body) throws Exception {
        return mvc.perform(post("/api/v1/itineraries/recompute").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)));
    }

    private static Map<String, Object> freeItem(long cost) {
        Map<String, Object> free = new LinkedHashMap<>();
        free.put("type", "FREE");
        free.put("slot", "MORNING");
        free.put("title", "Đi dạo");
        free.put("userCostVnd", cost);
        free.put("costPerPerson", true);
        return free;
    }

    private Map<String, Object> oneDay(Map<String, Object> req, List<Map<String, Object>> items) {
        req.put("days", 1);
        return Map.of("request", req, "days", List.of(Map.of("dayIndex", 1, "items", items)));
    }

    /** Review D10: userCostVnd 2^62 × 3 người từng làm tổng tiền âm (tràn long). */
    @Test
    void userCostAndBudgetAreCapped() throws Exception {
        Map<String, Object> req = request(1_000_000);
        req.put("adults", 3);
        recompute(oneDay(req, List.of(freeItem(1L << 62))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value(org.hamcrest.Matchers.endsWith("userCostVnd")));

        // Trần 1 tỷ × 20 người × 30 mục vẫn ra tổng dương, có OVER_BUDGET
        Map<String, Object> big = request(1_000_000);
        big.put("adults", 10);
        big.put("children", 10);
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < 30; i++) items.add(freeItem(1_000_000_000L));
        recompute(oneDay(big, items))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totals.other").value(600_000_000_000L))
            .andExpect(jsonPath("$.warnings[?(@.code == 'OVER_BUDGET')]").exists());

        Map<String, Object> huge = request(Long.MAX_VALUE);
        generate(huge).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("budgetVnd"));
        huge.put("budgetVnd", 100_000_000_001L);
        generate(huge).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("budgetVnd"));
    }

    /** Review D10: ngày cực trị từng gây 500 (plusDays tràn); BE chặn ngoài khoảng hợp lệ. Đồng hồ test: 2026-11-16. */
    @Test
    void startDateMustBeInRange() throws Exception {
        for (String date : List.of("+999999999-12-31", "1900-01-01", "2026-11-14", "2028-11-17")) {
            Map<String, Object> r = request(15_000_000);
            r.put("startDate", date);
            generate(r).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("startDate"));
        }
        Map<String, Object> yesterday = request(15_000_000);
        yesterday.put("startDate", "2026-11-15");
        generate(yesterday).andExpect(status().isOk());

        Map<String, Object> far = request(1_000_000);
        far.put("startDate", "+999999999-12-31");
        recompute(oneDay(far, List.of(freeItem(0)))).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("startDate"));
        // Sửa lộ trình đã lưu của chuyến vừa qua vẫn được
        Map<String, Object> past = request(1_000_000);
        past.put("startDate", "2026-01-01");
        recompute(oneDay(past, List.of(freeItem(0)))).andExpect(status().isOk());
    }

    /** Review D10: gửi lodging AUTO cho lộ trình nhiều ngày từng làm mất tiền khách sạn không cảnh báo. */
    @Test
    void recomputeOfMultiDayTripRejectsAutoLodging() throws Exception {
        Map<String, Object> req = request(15_000_000); // lodging AUTO, 3 ngày
        List<Map<String, Object>> days = new ArrayList<>();
        for (int i = 1; i <= 3; i++) days.add(Map.of("dayIndex", i, "items", List.of()));
        recompute(Map.of("request", req, "days", days))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("lodging.mode"));
    }

    /** MANUAL không có zone dù client gửi; AI không gửi zone thì về "Ngày n". */
    @Test
    void manualRecomputeIgnoresZone() throws Exception {
        Map<String, Object> req = request(1_000_000);
        req.put("mode", "MANUAL");
        req.put("days", 1);
        recompute(Map.of("request", req,
                "days", List.of(Map.of("dayIndex", 1, "items", List.of(freeItem(0)), "zone", "BA_NA"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.days[0].zone").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.days[0].title").value("Ngày 1"));
    }

    /** Review D10 vòng 2: AUTO mà không có khách sạn → request trả về là NONE, recompute bằng nguyên `plan.request` vẫn 200. */
    @Test
    void autoWithoutAnyHotelEchoesNoneAndRecomputes() throws Exception {
        jdbc.sql("UPDATE place SET status = 'DRAFT' WHERE category = 'HOTEL'").update();
        Map<String, Object> plan = json.readValue(generate(request(15_000_000))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.hotel").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.request.lodging.mode").value("NONE"))
            .andReturn().getResponse().getContentAsString(), Map.class);

        List<Map<String, Object>> days = new ArrayList<>();
        for (Map<String, Object> day : (List<Map<String, Object>>) plan.get("days")) {
            days.add(Map.of("dayIndex", day.get("dayIndex"), "items", List.of()));
        }
        recompute(Map.of("request", plan.get("request"), "days", days))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totals.lodging").value(0));
    }

    /** Review D10 vòng 2: PLACE thiếu placeId từng ra 200 không khách sạn, không cảnh báo. */
    @Test
    void recomputeRejectsPlaceLodgingWithoutId() throws Exception {
        Map<String, Object> req = request(15_000_000);
        req.put("lodging", Map.of("mode", "PLACE"));
        List<Map<String, Object>> days = new ArrayList<>();
        for (int i = 1; i <= 3; i++) days.add(Map.of("dayIndex", i, "items", List.of()));
        recompute(Map.of("request", req, "days", days))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("lodging.placeId"));
    }
}
