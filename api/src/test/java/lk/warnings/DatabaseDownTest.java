package lk.warnings;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DirtiesContext
class DatabaseDownTest extends OracleTest {
    @Autowired MockMvc mvc;
    @Autowired HikariDataSource pool;

    @Test void a_dead_database_gives_a_clear_503_and_a_red_health_check() throws Exception {
        mvc.perform(get("/api/v1/divisions")).andExpect(status().isOk());
        pool.close();
        // The areas were read before and are kept, so the map still works.
        mvc.perform(get("/api/v1/divisions")).andExpect(status().isOk());
        // Someone who was signed in: the session is read in a filter, before any controller.
        mvc.perform(get("/api/v1/session").cookie(new Cookie("SESSION", "MDAwMDAwMDAtMDAwMC0wMDAwLTAwMDAtMDAwMDAwMDAwMDAw")))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.detail").value("The database is not answering. Try again soon."))
            .andExpect(content().string(not(containsString("Hikari"))));
        // A limit opens a transaction, which fails in its own way.
        new Visitor(mvc).send(post("/api/v1/session"), "email", "a@example.com", "password", "x")
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.status").value(503));
        mvc.perform(get("/actuator/health")).andExpect(status().isServiceUnavailable());
    }
}
