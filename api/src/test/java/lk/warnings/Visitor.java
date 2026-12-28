package lk.warnings;

import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * One browser: its own network address, and cookies that it keeps and sends back, the anti-forgery one included.
 * Never use Spring's csrf() helper instead: it changes the shared filter, and later tests then fail with 403.
 */
public class Visitor {
    public static final JsonMapper JSON = new JsonMapper();
    public static final String PASSWORD = "blue kettle rain " + System.nanoTime();   // made up for each run
    /** A browser's public key: the one in the example of RFC 8291. */
    public static final String BROWSER_KEY = "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";
    private static final AtomicInteger NEXT = new AtomicInteger();

    public final Map<String, Cookie> cookies = new LinkedHashMap<>();
    public final String address = "10.1." + NEXT.incrementAndGet() / 250 + "." + (1 + NEXT.get() % 250);
    private final MockMvc mvc;

    public Visitor(MockMvc mvc) throws Exception {
        this.mvc = mvc;
        send(MockMvcRequestBuilders.get("/api/v1/session"));
    }

    /** A browser in which a new person has just signed up, with a code from the test inbox. */
    public static Visitor signedUp(MockMvc mvc, GenericContainer<?> inbox, String email) throws Exception {
        Visitor v = new Visitor(mvc);
        v.send(MockMvcRequestBuilders.post("/api/v1/account/code"), "email", email, "language", "en").andExpect(status().isAccepted());
        v.send(MockMvcRequestBuilders.post("/api/v1/account"), "email", email, "code", codeIn(mail(inbox, email, 0)), "password", PASSWORD)
            .andExpect(status().isCreated()).andExpect(jsonPath("$.email").value(email));
        return v;
    }

    public static <T> List<T> together(int times, Callable<T> work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(times);
        try {
            var all = new ArrayList<T>();
            for (var f : pool.invokeAll(Collections.nCopies(times, work))) all.add(f.get());
            return all;
        } finally {
            pool.shutdown();
        }
    }

    public static String newEmail() {
        return "person" + NEXT.incrementAndGet() + "." + System.nanoTime() + "@example.com";
    }

    public ResultActions send(MockHttpServletRequestBuilder request, Object... body) throws Exception {
        request.with(r -> {
            r.setRemoteAddr(address);
            return r;
        });
        if (!cookies.isEmpty()) request.cookie(cookies.values().toArray(Cookie[]::new));
        if (cookies.containsKey("XSRF-TOKEN")) request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN").getValue());
        if (body.length > 0) {
            Map<String, Object> json = new LinkedHashMap<>();
            for (int i = 0; i < body.length; i += 2) json.put((String) body[i], body[i + 1]);
            request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(json));
        }
        ResultActions answer = mvc.perform(request);
        for (Cookie c : answer.andReturn().getResponse().getCookies()) {
            if (c.getMaxAge() == 0) cookies.remove(c.getName());
            else cookies.put(c.getName(), c);
        }
        return answer;
    }

    /** Waits for the newest mail to this address, after the {@code seen} earlier ones. */
    public static JsonNode mail(GenericContainer<?> inbox, String email, int seen) throws Exception {
        long end = System.currentTimeMillis() + 10_000;
        while (true) {
            JsonNode found = get(inbox, "/api/v1/search?query=to:%22" + email + "%22").get("messages");
            if (found.size() > seen) return get(inbox, "/api/v1/message/" + found.get(0).get("ID").asString());
            if (System.currentTimeMillis() > end) throw new AssertionError("No mail number " + (seen + 1));
            Thread.sleep(50);
        }
    }

    /** Newest first. */
    public static List<String> subjects(GenericContainer<?> inbox, String email) throws Exception {
        List<String> all = new ArrayList<>();
        for (JsonNode mail : get(inbox, "/api/v1/search?query=to:%22" + email + "%22").get("messages")) all.add(mail.get("Subject").asString());
        return all;
    }

    public static int mails(GenericContainer<?> inbox, String email) throws Exception {
        return get(inbox, "/api/v1/search?query=to:%22" + email + "%22").get("messages").size();
    }

    public static String codeIn(JsonNode mail) {
        Matcher m = Pattern.compile("\\b\\d{6}\\b").matcher(mail.get("Text").asString());
        if (!m.find()) throw new AssertionError("No code in the mail");
        return m.group();
    }

    private static JsonNode get(GenericContainer<?> inbox, String path) throws Exception {
        URI uri = URI.create("http://" + inbox.getHost() + ":" + inbox.getMappedPort(8025) + path);
        return JSON.readTree(HttpClient.newHttpClient().send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString()).body());
    }
}
