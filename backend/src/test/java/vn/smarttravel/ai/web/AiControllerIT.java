package vn.smarttravel.ai.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
@AutoConfigureMockMvc
class AiControllerIT {

    @Autowired MockMvc mvc;

    @Test
    void statusIsPublic() throws Exception {
        mvc.perform(get("/api/v1/ai/status"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.online").value(true));
        mvc.perform(head("/api/v1/ai/status")).andExpect(status().isOk());
    }

    @Test
    void otherMethodsAndPathsAreNotOpen() throws Exception {
        mvc.perform(post("/api/v1/ai/status")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/ai/other")).andExpect(status().isUnauthorized());
    }
}
