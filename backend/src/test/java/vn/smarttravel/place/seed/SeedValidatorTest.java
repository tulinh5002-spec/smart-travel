package vn.smarttravel.place.seed;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import vn.smarttravel.place.seed.SeedData.AreaSeed;
import vn.smarttravel.place.seed.SeedData.HoursSeed;
import vn.smarttravel.place.seed.SeedData.PlaceSeed;
import vn.smarttravel.place.seed.SeedData.PriceSeed;
import vn.smarttravel.place.seed.SeedData.TagSeed;

import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SeedValidatorTest {

    private static SeedData real() {
        return new SeedService(null, JsonMapper.builder().build()).read();
    }

    // ---- File seed thật ----

    @Test
    void realSeedFilesAreValid() {
        SeedData d = real(); // read() đã validate; ném lỗi nếu file sai
        assertThat(SeedValidator.collect(d)).isEmpty();
    }

    @Test
    void realSeedHasEnoughPlacesAndCoversCoreCategories() {
        SeedData d = real();
        assertThat(d.places()).hasSizeGreaterThanOrEqualTo(15);
        Set<String> categories = d.places().stream().map(PlaceSeed::category).collect(Collectors.toSet());
        // Lộ trình cần ít nhất khách sạn, chỗ ăn và điểm tham quan.
        assertThat(categories).contains("ATTRACTION", "FOOD", "HOTEL");
    }

    @Test
    void realSeedUsesEveryZone() {
        Set<String> zones = real().areas().stream().map(AreaSeed::zone).collect(Collectors.toSet());
        assertThat(zones).containsExactlyInAnyOrder("TRUNG_TAM", "NAM", "BA_NA", "MY_SON", "CU_LAO_CHAM");
    }

    // ---- Các trường hợp lỗi: sửa đúng một chỗ trên dữ liệu hợp lệ ----

    private static SeedData withPlace(UnaryOperator<PlaceSeed> change) {
        SeedData d = real();
        List<PlaceSeed> places = new java.util.ArrayList<>(d.places());
        places.set(0, change.apply(places.get(0)));
        return new SeedData(d.areas(), d.tags(), places);
    }

    private static PlaceSeed copy(PlaceSeed p, String slug, String category, String area, List<String> tags,
                                  double lat, double lng, int visit, int level, List<PriceSeed> prices,
                                  HoursSeed hours) {
        return new PlaceSeed(slug, p.name(), category, area, tags, p.address(), lat, lng, p.description(),
            visit, level, p.imageUrl(), p.imageCredit(), prices, hours,
            p.indoor(), p.images(), p.highlights(), p.tips());
    }

    private static PlaceSeed withV4(PlaceSeed p, String imageUrl, List<String> images,
                                    List<String> highlights, List<String> tips) {
        return new PlaceSeed(p.slug(), p.name(), p.category(), p.area(), p.tags(), p.address(), p.lat(), p.lng(),
            p.description(), p.avgVisitMinutes(), p.priceLevel(), imageUrl, p.imageCredit(), p.prices(), p.hours(),
            p.indoor(), images, highlights, tips);
    }

    @Test
    void v4FieldsAreOptional() {
        SeedData d = withPlace(p -> withV4(p, null, null, null, null));
        assertThat(SeedValidator.collect(d)).isEmpty();
    }

    @Test
    void rejectsBadImageUrls() {
        SeedData d = withPlace(p -> withV4(p, "javascript:alert(1)", List.of("http://x.vn/a.jpg"), null, null));
        assertThat(SeedValidator.collect(d))
            .anyMatch(s -> s.contains("imageUrl"))
            .anyMatch(s -> s.contains("images"));
    }

    @Test
    void imageUrlRules() {
        // Trình duyệt hiểu "/\host" và "//host" là URL tới host khác
        for (String bad : List.of("/\\evil.com/a.jpg", "//evil.com/a.jpg", "/images/../x.jpg", "/images/a b.jpg",
                "http://x.vn/a.jpg", "javascript:alert(1)", "/uploads/a.jpg", "https://x.vn/a\\b.jpg", "https:///a.jpg")) {
            assertThat(vn.smarttravel.place.domain.PlaceRules.isSafeImageUrl(bad)).as(bad).isFalse();
        }
        for (String ok : List.of("/images/places/ba-na-hills.jpg", "https://cdn.example.com/p/1.webp")) {
            assertThat(vn.smarttravel.place.domain.PlaceRules.isSafeImageUrl(ok)).as(ok).isTrue();
        }
    }

    @Test
    void rejectsBlankOrTooManyHighlightsAndTips() {
        SeedData d = withPlace(p -> withV4(p, p.imageUrl(), null, List.of(" "),
            java.util.Collections.nCopies(SeedValidator.MAX_LIST_ITEMS + 1, "Mẹo")));
        assertThat(SeedValidator.collect(d))
            .anyMatch(s -> s.contains("highlights") && s.contains("rỗng"))
            .anyMatch(s -> s.contains("tips") && s.contains("tối đa"));
    }

    @Test
    void rejectsReservedSlug() {
        SeedData d = withPlace(p -> copy(p, "autocomplete", p.category(), p.area(), p.tags(), p.lat(), p.lng(),
            p.avgVisitMinutes(), p.priceLevel(), p.prices(), p.hours()));
        assertThat(SeedValidator.collect(d)).anyMatch(s -> s.contains("dành riêng"));
    }

    @Test
    void rejectsSwappedCoordinates() {
        SeedData d = withPlace(p -> copy(p, p.slug(), p.category(), p.area(), p.tags(), p.lng(), p.lat(),
            p.avgVisitMinutes(), p.priceLevel(), p.prices(), p.hours()));
        assertThat(SeedValidator.collect(d)).anyMatch(s -> s.contains("toạ độ ngoài khung"));
    }

    @Test
    void rejectsUnknownTagAndArea() {
        SeedData d = withPlace(p -> copy(p, p.slug(), p.category(), "khong-co", List.of("khong-co-tag"),
            p.lat(), p.lng(), p.avgVisitMinutes(), p.priceLevel(), p.prices(), p.hours()));
        List<String> errors = SeedValidator.collect(d);
        assertThat(errors).anyMatch(s -> s.contains("area không tồn tại"));
        assertThat(errors).anyMatch(s -> s.contains("tag không tồn tại"));
    }

    @Test
    void rejectsBadEnumsAndRanges() {
        SeedData d = withPlace(p -> copy(p, p.slug(), "KHONG_PHAI_LOAI", p.area(), p.tags(), p.lat(), p.lng(),
            0, 9, p.prices(), p.hours()));
        List<String> errors = SeedValidator.collect(d);
        assertThat(errors).anyMatch(s -> s.contains("category không hợp lệ"));
        assertThat(errors).anyMatch(s -> s.contains("avgVisitMinutes"));
        assertThat(errors).anyMatch(s -> s.contains("priceLevel"));
    }

    @Test
    void rejectsMinGreaterThanMaxAndBadDate() {
        SeedData d = withPlace(p -> copy(p, p.slug(), p.category(), p.area(), p.tags(), p.lat(), p.lng(),
            p.avgVisitMinutes(), p.priceLevel(),
            List.of(new PriceSeed("TICKET_ADULT", "Vé", 200_000, 100_000, "11/11/2026")), p.hours()));
        List<String> errors = SeedValidator.collect(d);
        assertThat(errors).anyMatch(s -> s.contains("minVnd > maxVnd"));
        assertThat(errors).anyMatch(s -> s.contains("surveyedAt"));
    }

    @Test
    void rejectsBadOpeningHours() {
        SeedData d = withPlace(p -> copy(p, p.slug(), p.category(), p.area(), p.tags(), p.lat(), p.lng(),
            p.avgVisitMinutes(), p.priceLevel(), p.prices(), new HoursSeed(List.of(1, 1, 8), "08:00", "08:00")));
        List<String> errors = SeedValidator.collect(d);
        assertThat(errors).anyMatch(s -> s.contains("hours.days trùng"));
        assertThat(errors).anyMatch(s -> s.contains("hours.days ngoài 1..7"));
        assertThat(errors).anyMatch(s -> s.contains("hours.open trùng hours.close"));
    }

    @Test
    void acceptsOvernightHours() {
        SeedData d = withPlace(p -> copy(p, p.slug(), p.category(), p.area(), p.tags(), p.lat(), p.lng(),
            p.avgVisitMinutes(), p.priceLevel(), p.prices(), new HoursSeed(List.of(5, 6), "18:00", "02:00")));
        assertThat(SeedValidator.collect(d)).noneMatch(s -> s.contains("hours"));
    }

    @Test
    void rejectsDuplicateAndMalformedSlugs() {
        SeedData d = real();
        List<PlaceSeed> places = new java.util.ArrayList<>(d.places());
        PlaceSeed first = places.get(0);
        places.add(first); // trùng slug
        places.set(1, copy(places.get(1), "Slug Sai", places.get(1).category(), places.get(1).area(),
            places.get(1).tags(), places.get(1).lat(), places.get(1).lng(), places.get(1).avgVisitMinutes(),
            places.get(1).priceLevel(), places.get(1).prices(), places.get(1).hours()));
        List<String> errors = SeedValidator.collect(new SeedData(d.areas(), d.tags(), places));
        assertThat(errors).anyMatch(s -> s.contains("slug trùng"));
        assertThat(errors).anyMatch(s -> s.contains("slug không hợp lệ"));
    }

    @Test
    void rejectsEmptyCollections() {
        assertThat(SeedValidator.collect(new SeedData(List.of(), List.of(new TagSeed("a", "A")), List.of())))
            .contains("areas rỗng", "places rỗng");
    }

    @Test
    void validateThrowsWithAllErrorsListed() {
        SeedData d = withPlace(p -> copy(p, p.slug(), "X", "khong-co", p.tags(), 0, 0,
            p.avgVisitMinutes(), p.priceLevel(), p.prices(), p.hours()));
        assertThatThrownBy(() -> SeedValidator.validate(d))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("không hợp lệ")
            .hasMessageContaining("category")
            .hasMessageContaining("area không tồn tại")
            .hasMessageContaining("toạ độ");
    }
}
