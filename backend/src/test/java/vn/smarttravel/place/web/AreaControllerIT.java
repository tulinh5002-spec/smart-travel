package vn.smarttravel.place.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
@AutoConfigureMockMvc
class AreaControllerIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    @Test
    void areasEndpointIsPublicAndReturnsEmptyList() throws Exception {
        mvc.perform(get("/api/v1/areas")).andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test
    void unknownApiIsDenied() throws Exception {
        mvc.perform(get("/api/v1/khong-ton-tai")).andExpect(status().is4xxClientError());
    }

    @Test
    void extensionsInstalled() {
        var exts = jdbc.sql("SELECT extname FROM pg_extension").query(String.class).list();
        assertThat(exts).contains("vector", "unaccent", "pg_trgm", "citext");
    }

    @Test
    void unaccentHandlesVietnamese() {
        String s = jdbc.sql("SELECT f_unaccent('Bà Nà Hills đẹp')").query(String.class).single();
        assertThat(s).isEqualTo("Ba Na Hills dep");
    }
}
