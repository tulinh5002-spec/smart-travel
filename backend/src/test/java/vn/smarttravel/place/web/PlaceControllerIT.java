package vn.smarttravel.place.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;
import vn.smarttravel.place.seed.SeedService;

import java.nio.charset.StandardCharsets;
import java.util.List;

import com.jayway.jsonpath.JsonPath;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
@AutoConfigureMockMvc
class PlaceControllerIT {

    @Autowired MockMvc mvc;
    @Autowired SeedService seed;
    @Autowired JdbcClient jdbc;
    @Autowired vn.smarttravel.place.service.StatsService stats;

    // Clock cố định (FixedClockTestConfiguration): thứ Hai 2026-11-16 06:00 giờ VN →
    // Ngũ Hành Sơn (07:00–17:30) chưa mở, Cầu Rồng (00:00–23:59) đang mở.

    @BeforeEach
    void load() {
        seed.load();
        // Context test dùng chung: cache 10 phút của /stats/public không được mang kết quả từ test khác sang
        stats.invalidate();
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM place").update();
        jdbc.sql("DELETE FROM area").update();
        jdbc.sql("DELETE FROM tag").update();
    }

    // ---------- list / filter ----------

    @Test
    void listIsPublicAndPaged() throws Exception {
        mvc.perform(get("/api/v1/places").param("size", "5"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(5)))
            .andExpect(jsonPath("$.page").value(0))
            .andExpect(jsonPath("$.size").value(5))
            .andExpect(jsonPath("$.total").value(15));
        mvc.perform(get("/api/v1/places").param("size", "5").param("page", "3"))
            .andExpect(jsonPath("$.items", hasSize(0)))
            .andExpect(jsonPath("$.total").value(15));
    }

    @Test
    void cardHasContractFields() throws Exception {
        mvc.perform(get("/api/v1/places").param("q", "ba na"))
            .andExpect(jsonPath("$.items[0].slug").value("ba-na-hills"))
            .andExpect(jsonPath("$.items[0].name").value("Bà Nà Hills"))
            .andExpect(jsonPath("$.items[0].category").value("ATTRACTION"))
            .andExpect(jsonPath("$.items[0].area.slug").value("ba-na-hoa-vang"))
            .andExpect(jsonPath("$.items[0].area.name").value("Bà Nà – Hòa Vang"))
            .andExpect(jsonPath("$.items[0].priceFrom").value(900000))
            .andExpect(jsonPath("$.items[0].tags", containsInAnyOrder("thien-nhien", "check-in", "gia-dinh")))
            .andExpect(jsonPath("$.items[0].indoor").value(false))
            .andExpect(jsonPath("$.items[0].avgVisitMinutes").value(480))
            .andExpect(jsonPath("$.items[0].favorite").value(nullValue()))
            .andExpect(jsonPath("$.items[0].distanceKm").doesNotExist());
    }

    @Test
    void draftPlacesAreHidden() throws Exception {
        jdbc.sql("UPDATE place SET status = 'DRAFT' WHERE slug = 'cau-rong'").update();
        mvc.perform(get("/api/v1/places").param("q", "cau rong"))
            .andExpect(jsonPath("$.items[*].slug", not(hasItem("cau-rong"))));
        mvc.perform(get("/api/v1/places/cau-rong")).andExpect(status().isNotFound());
    }

    @Test
    void filtersByCategoryAndArea() throws Exception {
        mvc.perform(get("/api/v1/places").param("category", "FOOD"))
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.items[*].category", everyItem(is("FOOD"))));
        mvc.perform(get("/api/v1/places").param("area", "son-tra"))
            .andExpect(jsonPath("$.items[*].slug",
                containsInAnyOrder("chua-linh-ung-son-tra", "bai-bien-my-khe")));
    }

    @Test
    void tagsFilterMatchesAnyTag() throws Exception {
        mvc.perform(get("/api/v1/places").param("tags", "tam-linh,mua-sam").param("size", "50"))
            .andExpect(jsonPath("$.items[*].slug", hasItems("ngu-hanh-son", "chua-linh-ung-son-tra", "cho-han")))
            .andExpect(jsonPath("$.items[*].slug", not(hasItem("cau-rong"))));
    }

    @Test
    void priceMaxTreatsNoPriceAsFree() throws Exception {
        mvc.perform(get("/api/v1/places").param("priceMax", "50000").param("size", "50"))
            .andExpect(jsonPath("$.items[*].slug", hasItems("cau-rong", "ngu-hanh-son")))
            .andExpect(jsonPath("$.items[*].slug", not(hasItem("ba-na-hills"))))
            .andExpect(jsonPath("$.items[*].priceFrom", everyItem(anyOf(nullValue(), lessThanOrEqualTo(50000)))));
        // total đếm sau bộ lọc giá (lọc nằm ngoài CTE), kể cả khi trang nhỏ hơn tổng.
        String all = body(get("/api/v1/places").param("priceMax", "50000").param("size", "50"));
        int n = JsonPath.<List<?>>read(all, "$.items").size();
        mvc.perform(get("/api/v1/places").param("priceMax", "50000").param("size", "2"))
            .andExpect(jsonPath("$.total").value(n))
            .andExpect(jsonPath("$.items", hasSize(2)));
        mvc.perform(get("/api/v1/places").param("priceMax", "50000").param("size", "2").param("page", "20"))
            .andExpect(jsonPath("$.total").value(n))
            .andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void searchCombinedWithFilterAndPaging() throws Exception {
        String all = body(get("/api/v1/places").param("q", "son").param("category", "ATTRACTION").param("size", "50"));
        List<String> slugs = JsonPath.read(all, "$.items[*].slug");
        org.assertj.core.api.Assertions.assertThat(slugs).hasSizeGreaterThanOrEqualTo(2)
            .contains("ngu-hanh-son", "thanh-dia-my-son");
        org.assertj.core.api.Assertions.assertThat(JsonPath.<List<String>>read(all, "$.items[*].category"))
            .containsOnly("ATTRACTION");
        for (int page = 0; page < slugs.size(); page++) {
            mvc.perform(get("/api/v1/places").param("q", "son").param("category", "ATTRACTION")
                    .param("size", "1").param("page", String.valueOf(page)))
                .andExpect(jsonPath("$.total").value(slugs.size()))
                .andExpect(jsonPath("$.items[0].slug").value(slugs.get(page)));
        }
    }

    private String body(org.springframework.test.web.servlet.RequestBuilder req) throws Exception {
        return mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void sortsByPrice() throws Exception {
        mvc.perform(get("/api/v1/places").param("sort", "price_desc").param("size", "2"))
            .andExpect(jsonPath("$.items[0].slug").value("novotel-danang-han-river"))
            .andExpect(jsonPath("$.items[1].slug").value("ba-na-hills"));
        mvc.perform(get("/api/v1/places").param("sort", "price").param("size", "50"))
            .andExpect(jsonPath("$.items[-1].slug").value("novotel-danang-han-river"));
    }

    @Test
    void sortsByRatingAndFiltersRatingMin() throws Exception {
        jdbc.sql("UPDATE place SET avg_rating = 4.8, review_count = 10 WHERE slug = 'cho-han'").update();
        jdbc.sql("UPDATE place SET avg_rating = 4.2, review_count = 5 WHERE slug = 'cau-rong'").update();
        mvc.perform(get("/api/v1/places").param("sort", "rating"))
            .andExpect(jsonPath("$.items[0].slug").value("cho-han"))
            .andExpect(jsonPath("$.items[1].slug").value("cau-rong"));
        // Không có q: "relevance" (mặc định) sắp như rating.
        mvc.perform(get("/api/v1/places"))
            .andExpect(jsonPath("$.items[0].slug").value("cho-han"))
            .andExpect(jsonPath("$.items[1].slug").value("cau-rong"));
        mvc.perform(get("/api/v1/places").param("ratingMin", "4.5"))
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].avgRating").value(4.8));
    }

    @Test
    void invalidParamsGive400() throws Exception {
        for (String[] p : new String[][] {
            {"category", "BEACH"}, {"sort", "name"}, {"size", "0"}, {"size", "51"}, {"page", "-1"},
            {"page", "abc"}, {"ratingMin", "6"}, {"ratingMin", "NaN"}, {"priceMax", "-1"}, {"q", "a".repeat(101)}}) {
            mvc.perform(get("/api/v1/places").param(p[0], p[1]))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value(p[0]))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
        }
        mvc.perform(get("/api/v1/places").param("q", "a".repeat(100))).andExpect(status().isOk());
        // 99 ký tự người dùng gõ; alias "bana" → "ba na" làm chuỗi dài 119 nhưng vẫn hợp lệ.
        mvc.perform(get("/api/v1/places").param("q", "bana ".repeat(20).strip())).andExpect(status().isOk());
    }

    @Test
    void controlCharactersGive400NotAuthError() throws Exception {
        for (String field : new String[] {"q", "area", "tags", "category"}) {
            mvc.perform(get("/api/v1/places").param(field, "ab\u0000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
        }
        mvc.perform(get("/api/v1/places/autocomplete").param("q", "ab\u0000"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("q"));
    }

    @Test
    void unsupportedFiltersAreRejectedNotIgnored() throws Exception {
        mvc.perform(get("/api/v1/places").param("favoritesOnly", "true"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("favoritesOnly"));
    }

    @Test
    void filtersByIndoor() throws Exception {
        // Seed: bảo tàng, chợ, 2 quán ăn, quán cà phê, khách sạn là trong nhà.
        mvc.perform(get("/api/v1/places").param("indoor", "true").param("size", "50"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(6))
            .andExpect(jsonPath("$.items[*].indoor", everyItem(is(true))))
            .andExpect(jsonPath("$.items[*].slug", hasItems("bao-tang-dieu-khac-cham", "cho-han")));
        mvc.perform(get("/api/v1/places").param("indoor", "false").param("size", "50"))
            .andExpect(jsonPath("$.total").value(9))
            .andExpect(jsonPath("$.items[*].indoor", everyItem(is(false))));
        mvc.perform(get("/api/v1/places").param("indoor", "maybe"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    // ---------- stats ----------

    @Test
    void publicStatsCountPublishedData() throws Exception {
        // Một địa điểm DRAFT không được đếm.
        jdbc.sql("UPDATE place SET status = 'DRAFT' WHERE slug = 'banh-xeo-ba-duong'").update();
        mvc.perform(get("/api/v1/stats/public"))
            .andExpect(status().isOk())
            // Header của controller phải thắng mặc định no-cache của Spring Security
            .andExpect(header().string("Cache-Control", "max-age=600, public"))
            .andExpect(jsonPath("$.places").value(14))
            .andExpect(jsonPath("$.foodPlaces").value(2))  // mi-quang (FOOD) + ca-phe-cong (CAFE)
            .andExpect(jsonPath("$.categories").value(6))
            .andExpect(jsonPath("$.tags").value(12));
    }

    // ---------- detail ----------

    @Test
    void detailReturnsFullPlace() throws Exception {
        mvc.perform(get("/api/v1/places/ngu-hanh-son"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.slug").value("ngu-hanh-son"))
            .andExpect(jsonPath("$.address").value(startsWith("81 Huyền Trân Công Chúa")))
            .andExpect(jsonPath("$.lat").value(16.004))
            .andExpect(jsonPath("$.avgVisitMinutes").value(120))
            .andExpect(jsonPath("$.description").isString())
            .andExpect(jsonPath("$.priceFrom").value(40000))
            .andExpect(jsonPath("$.prices", hasSize(2)))
            .andExpect(jsonPath("$.prices[0].type").value("TICKET_ADULT"))
            .andExpect(jsonPath("$.prices[0].minVnd").value(40000))
            .andExpect(jsonPath("$.prices[0].surveyedAt").value("2026-11-11"))
            .andExpect(jsonPath("$.openingHours", hasSize(7)))
            .andExpect(jsonPath("$.openingHours[0].dow").value(1))
            .andExpect(jsonPath("$.openingHours[0].open").value("07:00"))
            .andExpect(jsonPath("$.openingHours[0].close").value("17:30"))
            .andExpect(jsonPath("$.openNow").value(false))
            .andExpect(jsonPath("$.indoor").value(false))
            .andExpect(jsonPath("$.imageUrl").value("/images/places/ngu-hanh-son.jpg"))
            // Ảnh đầu của gallery là ảnh đại diện
            .andExpect(jsonPath("$.images[0]").value("/images/places/ngu-hanh-son.jpg"))
            .andExpect(jsonPath("$.highlights", hasSize(greaterThanOrEqualTo(2))))
            .andExpect(jsonPath("$.highlights[0]").isString())
            .andExpect(jsonPath("$.tips", hasSize(greaterThanOrEqualTo(2))));
    }

    @Test
    void detailWithoutImageHasEmptyGallery() throws Exception {
        mvc.perform(get("/api/v1/places/thanh-dia-my-son"))
            .andExpect(jsonPath("$.imageUrl").value(nullValue()))
            .andExpect(jsonPath("$.images", hasSize(0)));
    }

    @Test
    void nearbyIsWithin5kmSortedByDistanceAndExcludesSelf() throws Exception {
        mvc.perform(get("/api/v1/places/cau-rong"))
            .andExpect(jsonPath("$.openNow").value(true))
            .andExpect(jsonPath("$.nearby", not(empty())))
            .andExpect(jsonPath("$.nearby", hasSize(lessThanOrEqualTo(6))))
            .andExpect(jsonPath("$.nearby[*].slug", not(hasItem("cau-rong"))))
            .andExpect(jsonPath("$.nearby[*].slug", not(hasItem("ba-na-hills"))))
            .andExpect(jsonPath("$.nearby[*].distanceKm", everyItem(lessThanOrEqualTo(5.0))))
            .andExpect(jsonPath("$.nearby[0].area.slug").exists());
        // Mỹ Sơn cách mọi điểm khác > 5 km.
        mvc.perform(get("/api/v1/places/thanh-dia-my-son"))
            .andExpect(jsonPath("$.nearby", hasSize(0)));
    }

    @Test
    void similarIsSameCategoryOrAreaNotInNearbyAtMostThree() throws Exception {
        // Đủ dữ liệu: 3 điểm cùng loại.
        mvc.perform(get("/api/v1/places/thanh-dia-my-son"))
            .andExpect(jsonPath("$.similar", hasSize(3)))
            .andExpect(jsonPath("$.similar[*].category", everyItem(is("ATTRACTION"))))
            .andExpect(jsonPath("$.similar[*].slug", not(hasItem("thanh-dia-my-son"))));
        // Cù Lao Chàm: ACTIVITY duy nhất, khu vực chỉ có nó → không có gợi ý (không bù bằng điểm không liên quan).
        mvc.perform(get("/api/v1/places/cu-lao-cham"))
            .andExpect(jsonPath("$.similar", hasSize(0)));
        // Novotel: khách sạn duy nhất; 6 điểm cùng khu Hải Châu đều đã nằm trong nearby → similar rỗng.
        String body = body(get("/api/v1/places/novotel-danang-han-river"));
        List<String> nearby = JsonPath.read(body, "$.nearby[*].slug");
        List<String> nearbyAreas = JsonPath.read(body, "$.nearby[*].area.slug");
        List<String> similar = JsonPath.read(body, "$.similar[*].slug");
        org.assertj.core.api.Assertions.assertThat(nearbyAreas).containsOnly("hai-chau").hasSize(6);
        org.assertj.core.api.Assertions.assertThat(similar).isEmpty();
        org.assertj.core.api.Assertions.assertThat(nearby).doesNotContain("novotel-danang-han-river");
        // Khi đẩy một điểm Hải Châu ra xa (ngoài 5 km) thì nó trở lại similar vì cùng khu vực.
        jdbc.sql("UPDATE place SET lat = 16.15, lng = 108.14 WHERE slug = 'cho-han'").update();
        mvc.perform(get("/api/v1/places/novotel-danang-han-river"))
            .andExpect(jsonPath("$.nearby[*].slug", not(hasItem("cho-han"))))
            .andExpect(jsonPath("$.similar[*].slug", contains("cho-han")));
    }

    @Test
    void unknownSlugGives404() throws Exception {
        mvc.perform(get("/api/v1/places/khong-ton-tai"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    // ---------- autocomplete ----------

    @Test
    void autocompleteMatchesWordPrefixWithoutDiacritics() throws Exception {
        mvc.perform(get("/api/v1/places/autocomplete").param("q", "ngu h"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].slug").value("ngu-hanh-son"))
            .andExpect(jsonPath("$[0].name").value("Danh thắng Ngũ Hành Sơn"))
            .andExpect(jsonPath("$[0].area.name").value("Ngũ Hành Sơn"))
            .andExpect(jsonPath("$[0].id").isNumber());
        mvc.perform(get("/api/v1/places/autocomplete").param("q", "bana"))
            .andExpect(jsonPath("$[0].slug").value("ba-na-hills"));
    }

    @Test
    void autocompleteLimitsAndIgnoresShortQuery() throws Exception {
        mvc.perform(get("/api/v1/places/autocomplete").param("q", "c"))
            .andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/v1/places/autocomplete").param("q", "ca"))
            .andExpect(jsonPath("$", hasSize(lessThanOrEqualTo(8))));
        // Ký tự đại diện LIKE được coi là chữ thường: không khớp mọi tên.
        for (String wild : new String[] {"%_", "__", "%%", "\\%"}) {
            mvc.perform(get("/api/v1/places/autocomplete").param("q", wild))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        }
    }
}
