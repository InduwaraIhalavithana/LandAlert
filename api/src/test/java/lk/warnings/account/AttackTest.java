package lk.warnings.account;

import jakarta.servlet.http.Cookie;
import lk.warnings.OracleTest;
import lk.warnings.Visitor;
import lk.warnings.web.Refused;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Requests no honest page would send. The answer is always a short 4xx, never a 500, a database error or a way in. */
@ExtendWith(OutputCaptureExtension.class)
class AttackTest extends OracleTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired AccountService accounts;
    @LocalServerPort int port;

    @Test void sql_in_a_field_or_cookie_is_only_text(CapturedOutput log) throws Exception {
        String victim = "o'brien." + System.nanoTime() + "@example.com";   // a quote is allowed in an address
        jdbc.sql("INSERT INTO app_user (email, password_hash) VALUES (?, '{noop}x')").param(victim).update();
        int before = jdbc.sql("SELECT COUNT(*) FROM app_user").query(Integer.class).single();
        for (String email : List.of("a'or'1'='1@example.com", "a'||'b@example.com", "'/**/or/**/1=1/**/--@example.com", "a@example.com' OR 1=1 --", "' OR '1'='1"))
            for (String password : List.of("x", "' OR '1'='1", "'; DROP TABLE app_user; --")) {
                Visitor v = new Visitor(mvc);
                int status = v.send(post("/api/v1/session"), "email", email, "password", password).andReturn().getResponse().getStatus();
                assertTrue(status == 400 || status == 401, email + " gave " + status);
                v.send(put("/api/v1/password"), "email", email, "code", "000000", "password", password + " long enough").andExpect(status().isBadRequest());
            }
        Visitor v = new Visitor(mvc);
        for (String id : List.of("x' OR '1'='1", "' UNION SELECT * FROM app_user --")) {
            v.cookies.put("SESSION", new Cookie("SESSION", Base64.getEncoder().encodeToString(id.getBytes(StandardCharsets.UTF_8))));
            v.send(get("/api/v1/session")).andExpect(status().isOk()).andExpect(jsonPath("$.email").doesNotExist());
        }
        assertEquals(before, jdbc.sql("SELECT COUNT(*) FROM app_user").query(Integer.class).single());
        assertFalse(log.getAll().contains("ORA-"), "An attack reached Oracle as SQL");
    }

    @Test void broken_requests_get_a_short_4xx(CapturedOutput log) throws Exception {
        Visitor v = new Visitor(mvc);
        String deep = "[".repeat(5000) + "]".repeat(5000);
        for (String body : List.of("", "{", "null", "[]", "\"text\"", "{\"email\":{\"a\":1},\"password\":\"x\"}", "{\"email\":null,\"password\":null}",
            "{\"email\":\"a@example.com\",\"password\":" + deep + "}", "{\"email\":\"a@example.com\",\"password\":\"" + "x".repeat(60_000) + "\"}",
            "{\"email\":\"a\\u0000@example.com\",\"password\":\"x\"}")) {
            var answer = v.send(post("/api/v1/session").contentType("application/json").content(body)).andReturn().getResponse();
            assertEquals(400, answer.getStatus(), body.substring(0, Math.min(60, body.length())));
            assertTrue(answer.getContentAsString().length() < 300 && !answer.getContentAsString().contains("Exception"), answer.getContentAsString());
        }
        v.send(post("/api/v1/session").contentType("application/json").content("{\"email\":\"a@example.com\",\"password\":\"a\\u0000b\"}")).andExpect(status().isUnauthorized());
        v.send(post("/api/v1/session").contentType("text/plain").content("x")).andExpect(status().isUnsupportedMediaType());
        v.send(patch("/api/v1/session").contentType("application/json").content("{}")).andExpect(status().isMethodNotAllowed());
        assertFalse(log.getAll().contains("Request failed"), "Something was treated as our own fault");
    }

    /** nginx replaces a faked address (NginxTest); this shows that the API then counts by the address nginx names. */
    @Test void the_limit_counts_the_visitor_that_nginx_names() throws Exception {
        for (int i = 0; i < AccountService.PER_ADDRESS; i++) {
            String email = Visitor.newEmail();
            assertThrows(Refused.class, () -> accounts.signIn(email, "x", "203.0.113.7"));
        }
        assertEquals(429, signInFrom("203.0.113.7"));
        assertEquals(401, signInFrom("203.0.113.8"));
    }

    private int signInFrom(String address) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/session"))
            .header("X-Forwarded-For", address).header("Cookie", "XSRF-TOKEN=t").header("X-XSRF-TOKEN", "t").header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"" + Visitor.newEmail() + "\",\"password\":\"x\"}")).build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
