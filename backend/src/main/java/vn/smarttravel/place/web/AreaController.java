package vn.smarttravel.place.web;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class AreaController {

    public record AreaDto(String slug, String name, String zone, double lat, double lng) {}

    public record TagDto(String slug, String name) {}

    private final JdbcClient jdbc;

    public AreaController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/areas")
    public List<AreaDto> areas() {
        return jdbc.sql("SELECT slug, name, zone, lat, lng FROM area ORDER BY name")
            .query(AreaDto.class).list();
    }

    @GetMapping("/tags")
    public List<TagDto> tags() {
        return jdbc.sql("SELECT slug, name FROM tag ORDER BY name")
            .query(TagDto.class).list();
    }
}
