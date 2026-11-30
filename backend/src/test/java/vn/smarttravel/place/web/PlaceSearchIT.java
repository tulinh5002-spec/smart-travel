package vn.smarttravel.place.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;
import vn.smarttravel.place.seed.SeedService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Bảng truy vấn search (docs/TECH.md 6.3, PRD US2.1) chạy trên dữ liệu seed hiện có. */
@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
@AutoConfigureMockMvc
class PlaceSearchIT {

    @Autowired MockMvc mvc;
    @Autowired SeedService seed;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void load() {
        seed.load();
    }

    // Container dùng chung với AreaControllerIT (đòi /areas rỗng) nên phải dọn.
    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM place").update();
        jdbc.sql("DELETE FROM area").update();
        jdbc.sql("DELETE FROM tag").update();
    }

    private List<String> slugs(String q) throws Exception {
        String body = mvc.perform(get("/api/v1/places").param("q", q))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return com.jayway.jsonpath.JsonPath.read(body, "$.items[*].slug");
    }

    @ParameterizedTest(name = "[{index}] \"{0}\" → {1}")
    @CsvSource({
        // có dấu / không dấu / viết hoa
        "ba na,               ba-na-hills",
        "Bà Nà,               ba-na-hills",
        "BÀ NÀ HILLS,         ba-na-hills",
        "cau rong,            cau-rong",
        "Cầu Rồng,            cau-rong",
        "ngu hanh son,        ngu-hanh-son",
        "Ngũ Hành Sơn,        ngu-hanh-son",
        "linh ung,            chua-linh-ung-son-tra",
        "mỹ khê,              bai-bien-my-khe",
        "dieu khac cham,      bao-tang-dieu-khac-cham",
        "chợ hàn,             cho-han",
        "mi quang,            mi-quang-ba-mua",
        "banh xeo,            banh-xeo-ba-duong",
        "cong ca phe,         ca-phe-cong-bach-dang",
        "hoi an,              pho-co-hoi-an",
        "my son,              thanh-dia-my-son",
        "cu lao cham,         cu-lao-cham",
        "novotel,             novotel-danang-han-river",
        // alias
        "bana,                ba-na-hills",
        "hoian,               pho-co-hoi-an",
        // gõ sai
        "cau rongg,           cau-rong",
        "deo hai vn,          deo-hai-van",
        "ngu hanh sonn,       ngu-hanh-son",
        // chỉ khớp nhờ ngưỡng 0,35 (word_similarity ≈ 0,545; FTS không khớp; ngưỡng mặc định 0,6 sẽ loại)
        "nguhanh,             ngu-hanh-son",
    })
    void expectedPlaceInTop3(String q, String expected) throws Exception {
        List<String> result = slugs(q);
        assertThat(result.subList(0, Math.min(3, result.size()))).as("q=%s → %s", q, result).contains(expected);
    }

    @Test
    void nonsenseQueryReturnsEmpty() throws Exception {
        assertThat(slugs("xyzqwv")).isEmpty();
    }
}
