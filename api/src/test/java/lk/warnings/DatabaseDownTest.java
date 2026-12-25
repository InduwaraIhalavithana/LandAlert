package lk.warnings;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DirtiesContext
class DatabaseDownTest extends OracleTest {
    @Autowired MockMvc mvc;
    @Autowired HikariDataSource pool;
    @LocalServerPort int port;

    @Test void a_dead_database_gives_a_clear_503_and_a_red_health_check() throws Exception {
        mvc.perform(get("/api/v1/divisions")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/reports")).andExpect(status().isOk());
        pool.close();
        // The areas and the reports were read before and are kept, so the map still works: for a guest and for someone who is signed in.
        Cookie session = new Cookie("SESSION", "MDAwMDAwMDAtMDAwMC0wMDAwLTAwMDAtMDAwMDAwMDAwMDAw");
        for (String open : List.of("/api/v1/divisions", "/api/v1/reports")) {
            assertEquals(200, onTheRealServer(open, null), open);
            assertEquals(200, onTheRealServer(open, session), open);
        }
        // Where someone is needs no database either. The token is only compared with its own cookie.
        assertEquals(200, whereIsThis(session));
        // Everything else reads the session first, in a filter before any controller.
        mvc.perform(get("/api/v1/session").cookie(session))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.detail").value("The database is not answering. Try again soon."))
            .andExpect(content().string(not(containsString("Hikari"))));
        // A limit opens a transaction, which fails in its own way.
        new Visitor(mvc).send(post("/api/v1/session"), "email", "a@example.com", "password", "x")
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.status").value(503));
        mvc.perform(get("/actuator/health")).andExpect(status().isServiceUnavailable());
    }

    private int whereIsThis(Cookie session) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/divisions/here"))
            .header("Content-Type", "application/json").header("X-XSRF-TOKEN", "made-up")
            .header("Cookie", "XSRF-TOKEN=made-up; " + session.getName() + "=" + session.getValue())
            .POST(HttpRequest.BodyPublishers.ofString("{\"latitude\": 6.81472, \"longitude\": 79.88535}"));
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /** Spring reads the session in more places there than in MockMvc. */
    private int onTheRealServer(String path, Cookie session) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (session != null) request.header("Cookie", session.getName() + "=" + session.getValue());
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
