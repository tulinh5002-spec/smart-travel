package vn.smarttravel.place.seed;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
@AutoConfigureMockMvc
class SeedServiceIT {

    @Autowired SeedService seed;
    @Autowired JdbcClient jdbc;
    @Autowired MockMvc mvc;

    // Container dùng chung với các IT khác (vd. AreaControllerIT đòi /areas rỗng) nên phải dọn sau mỗi test.
    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM place").update(); // cascade: place_tag, place_price, opening_hours
        jdbc.sql("DELETE FROM area").update();
        jdbc.sql("DELETE FROM tag").update();
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    @Test
    void loadsAllSeedData() {
        SeedService.Result r = seed.load();

        assertThat(r.places()).isGreaterThanOrEqualTo(15);
        assertThat(count("place")).isEqualTo(r.places());
        assertThat(count("area")).isEqualTo(r.areas());
        assertThat(count("tag")).isEqualTo(r.tags());
        assertThat(jdbc.sql("SELECT count(*) FROM place WHERE status <> 'PUBLISHED'").query(Long.class).single()).isZero();
    }

    @Test
    void isIdempotentWhenRunTwice() {
        seed.load();
        long places = count("place"), tags = count("place_tag"), prices = count("place_price"), hours = count("opening_hours");

        seed.load();

        assertThat(count("place")).isEqualTo(places);
        assertThat(count("place_tag")).isEqualTo(tags);
        assertThat(count("place_price")).isEqualTo(prices);
        assertThat(count("opening_hours")).isEqualTo(hours);
    }

    @Test
    void rerunKeepsRatingCountersAndPicksUpEditedContent() {
        seed.load();
        jdbc.sql("UPDATE place SET avg_rating = 4.5, review_count = 7, description = 'cũ' WHERE slug = 'cau-rong'").update();

        seed.load();

        var row = jdbc.sql("SELECT avg_rating, review_count, description FROM place WHERE slug = 'cau-rong'")
            .query((rs, i) -> new Object[] {rs.getBigDecimal(1), rs.getInt(2), rs.getString(3)}).single();
        assertThat(row[0].toString()).isEqualTo("4.50"); // review quản lý, seed không ghi đè
        assertThat(row[1]).isEqualTo(7);
        assertThat((String) row[2]).isNotEqualTo("cũ"); // nội dung được lấy lại từ file seed
    }

    @Test
    void storesMoneyAsVndAndOpeningHoursPerDay() {
        seed.load();

        long adult = jdbc.sql("""
                SELECT pp.min_vnd FROM place_price pp JOIN place p ON p.id = pp.place_id
                WHERE p.slug = 'ba-na-hills' AND pp.price_type = 'TICKET_ADULT'""").query(Long.class).single();
        assertThat(adult).isEqualTo(900_000L);

        assertThat(jdbc.sql("""
                SELECT count(*) FROM opening_hours oh JOIN place p ON p.id = oh.place_id
                WHERE p.slug = 'ba-na-hills'""").query(Long.class).single()).isEqualTo(7);
        // Khách sạn không khai báo giờ mở cửa => không có dòng nào.
        assertThat(jdbc.sql("""
                SELECT count(*) FROM opening_hours oh JOIN place p ON p.id = oh.place_id
                WHERE p.slug = 'novotel-danang-han-river'""").query(Long.class).single()).isZero();
    }

    @Test
    void linksTagsToPlaces() {
        seed.load();

        var tags = jdbc.sql("""
                SELECT t.slug FROM place_tag pt JOIN tag t ON t.id = pt.tag_id JOIN place p ON p.id = pt.place_id
                WHERE p.slug = 'bai-bien-my-khe'""").query(String.class).list();
        assertThat(tags).containsExactlyInAnyOrder("bien", "gia-dinh", "mien-phi");
    }

    @Test
    void seededPlacesAreSearchableWithoutDiacritics() {
        seed.load();

        // Cùng cách tìm kiếm như TECH.md 6.3: bỏ dấu + tsvector 'simple'.
        var slugs = jdbc.sql("""
                SELECT slug FROM place
                WHERE search_tsv @@ websearch_to_tsquery('simple', f_unaccent('ba na'))""").query(String.class).list();
        assertThat(slugs).contains("ba-na-hills");

        var fuzzy = jdbc.sql("""
                SELECT slug FROM place WHERE word_similarity(f_unaccent('hoi an'), f_unaccent(name)) > 0.35""")
            .query(String.class).list();
        assertThat(fuzzy).contains("pho-co-hoi-an");
    }

    @Test
    void areasAndTagsEndpointsReturnSeededRows() throws Exception {
        seed.load();

        mvc.perform(get("/api/v1/areas")).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value((int) count("area")))
            .andExpect(jsonPath("$[?(@.slug=='hoi-an')].zone").value("NAM"));
        mvc.perform(get("/api/v1/tags")).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(12));
    }

    @Test
    void failedValidationWritesNothing() {
        SeedData good = seed.read();
        var bad = new SeedData(good.areas(), good.tags(), java.util.List.of(
            new SeedData.PlaceSeed("loi", "Lỗi", "ATTRACTION", "khong-co", java.util.List.of(), null, 0, 0, null,
                60, 1, null, null, java.util.List.of(), null, null, null, null, null)));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> seed.load(bad))
            .isInstanceOf(IllegalStateException.class);

        assertThat(count("place")).isZero();
        assertThat(count("area")).isZero(); // validate chạy trước khi ghi bất cứ thứ gì
    }
}
