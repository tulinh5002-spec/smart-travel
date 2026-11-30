package vn.smarttravel.place.seed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Nạp area/tag/place (kèm tag, giá, giờ mở cửa) từ resources/seed/*.json. Idempotent: khoá theo slug,
 * chạy lại chỉ cập nhật nội dung. Không đụng avg_rating/review_count (do review tính).
 */
@Service
public class SeedService {

    public record Result(int areas, int tags, int places) {}

    private static final Logger log = LoggerFactory.getLogger(SeedService.class);

    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public SeedService(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** Đọc file seed trong classpath và kiểm tra, chưa ghi DB. */
    public SeedData read() {
        SeedData data = new SeedData(
            readList("seed/areas.json", new TypeReference<List<SeedData.AreaSeed>>() {}),
            readList("seed/tags.json", new TypeReference<List<SeedData.TagSeed>>() {}),
            readList("seed/places.json", new TypeReference<List<SeedData.PlaceSeed>>() {}));
        SeedValidator.validate(data);
        return data;
    }

    @Transactional
    public Result load() {
        return load(read());
    }

    @Transactional
    public Result load(SeedData data) {
        SeedValidator.validate(data);
        for (var a : data.areas()) upsertArea(a);
        for (var t : data.tags()) upsertTag(t);
        for (var p : data.places()) upsertPlace(p);
        Result r = new Result(data.areas().size(), data.tags().size(), data.places().size());
        log.info("Đã nạp seed: {} khu vực, {} tag, {} địa điểm", r.areas(), r.tags(), r.places());
        return r;
    }

    private <T> List<T> readList(String path, TypeReference<List<T>> type) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            // Nghiêm ngặt: field lạ (gõ sai tên) là lỗi chứ không bị bỏ qua âm thầm.
            return mapper.readerFor(type).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(in);
        } catch (IOException e) {
            throw new IllegalStateException("Không đọc được " + path + ": " + e.getMessage(), e);
        }
    }

    private void upsertArea(SeedData.AreaSeed a) {
        jdbc.sql("""
                INSERT INTO area (slug, name, zone, lat, lng) VALUES (:slug, :name, :zone, :lat, :lng)
                ON CONFLICT (slug) DO UPDATE SET name = EXCLUDED.name, zone = EXCLUDED.zone,
                    lat = EXCLUDED.lat, lng = EXCLUDED.lng""")
            .param("slug", a.slug()).param("name", a.name()).param("zone", a.zone())
            .param("lat", a.lat()).param("lng", a.lng())
            .update();
    }

    private void upsertTag(SeedData.TagSeed t) {
        jdbc.sql("""
                INSERT INTO tag (slug, name) VALUES (:slug, :name)
                ON CONFLICT (slug) DO UPDATE SET name = EXCLUDED.name""")
            .param("slug", t.slug()).param("name", t.name())
            .update();
    }

    private void upsertPlace(SeedData.PlaceSeed p) {
        long id = jdbc.sql("""
                INSERT INTO place (slug, name, category, area_id, address, lat, lng, description,
                                   avg_visit_minutes, price_level, image_url, image_credit, status,
                                   indoor, images, highlights, tips)
                VALUES (:slug, :name, :category, (SELECT id FROM area WHERE slug = :area), :address, :lat, :lng,
                        :description, :visit, :level, :imageUrl, :imageCredit, 'PUBLISHED',
                        :indoor, :images, :highlights, :tips)
                ON CONFLICT (slug) DO UPDATE SET name = EXCLUDED.name, category = EXCLUDED.category,
                    area_id = EXCLUDED.area_id, address = EXCLUDED.address, lat = EXCLUDED.lat, lng = EXCLUDED.lng,
                    description = EXCLUDED.description, avg_visit_minutes = EXCLUDED.avg_visit_minutes,
                    price_level = EXCLUDED.price_level, image_url = EXCLUDED.image_url,
                    image_credit = EXCLUDED.image_credit, status = 'PUBLISHED',
                    indoor = EXCLUDED.indoor, images = EXCLUDED.images, highlights = EXCLUDED.highlights,
                    tips = EXCLUDED.tips, updated_at = now()
                RETURNING id""")
            .param("slug", p.slug()).param("name", p.name()).param("category", p.category())
            .param("area", p.area())
            .param("address", p.address(), Types.VARCHAR)
            .param("lat", p.lat()).param("lng", p.lng())
            .param("description", p.description(), Types.VARCHAR)
            .param("visit", p.avgVisitMinutes()).param("level", p.priceLevel())
            .param("imageUrl", p.imageUrl(), Types.VARCHAR)
            .param("imageCredit", p.imageCredit(), Types.VARCHAR)
            .param("indoor", p.isIndoor())
            .param("images", p.imagesOrEmpty().toArray(String[]::new))
            .param("highlights", p.highlightsOrEmpty().toArray(String[]::new))
            .param("tips", p.tipsOrEmpty().toArray(String[]::new))
            .query(Long.class).single();

        // Bảng con được thay mới hoàn toàn để seed là nguồn sự thật.
        jdbc.sql("DELETE FROM place_tag WHERE place_id = :id").param("id", id).update();
        for (String tag : p.tags()) {
            jdbc.sql("INSERT INTO place_tag (place_id, tag_id) SELECT :id, id FROM tag WHERE slug = :tag")
                .param("id", id).param("tag", tag).update();
        }

        jdbc.sql("DELETE FROM place_price WHERE place_id = :id").param("id", id).update();
        for (var pr : p.prices()) {
            jdbc.sql("""
                    INSERT INTO place_price (place_id, price_type, label, min_vnd, max_vnd, surveyed_at)
                    VALUES (:id, :type, :label, :min, :max, :surveyed)""")
                .param("id", id).param("type", pr.type()).param("label", pr.label())
                .param("min", pr.minVnd()).param("max", pr.maxVnd())
                .param("surveyed", LocalDate.parse(pr.surveyedAt()))
                .update();
        }

        jdbc.sql("DELETE FROM opening_hours WHERE place_id = :id").param("id", id).update();
        if (p.hours() != null) {
            LocalTime open = LocalTime.parse(p.hours().open());
            LocalTime close = LocalTime.parse(p.hours().close());
            for (int dow : p.hours().days()) {
                jdbc.sql("INSERT INTO opening_hours (place_id, dow, open_time, close_time) VALUES (:id, :dow, :open, :close)")
                    .param("id", id).param("dow", dow).param("open", open).param("close", close).update();
            }
        }
    }
}
