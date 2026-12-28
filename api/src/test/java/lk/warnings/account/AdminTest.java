package lk.warnings.account;

import lk.warnings.OracleTest;
import lk.warnings.Visitor;
import lk.warnings.admin.AdminLog;
import lk.warnings.admin.AdminLog.Action;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static lk.warnings.Visitor.PASSWORD;
import static lk.warnings.Visitor.newEmail;
import static lk.warnings.Visitor.together;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(OutputCaptureExtension.class)
class AdminTest extends OracleTest {
    private static final String LOG = "/api/v1/admin/log";
    private static final String OTHER = "green ladder moon " + System.nanoTime();

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired AccountService accounts;
    @Autowired AdminLog adminLog;
    @Autowired Users users;
    @Autowired PasswordEncoder encoder;
    @Autowired TransactionTemplate transaction;
    @Autowired ApplicationEventPublisher events;
    @Autowired RequestMappingHandlerMapping requestMappingHandlerMapping;

    // ---- small steps ----

    private static ResultActions signIn(Visitor v, String email, String password) throws Exception {
        return v.send(post("/api/v1/session"), "email", email, "password", password);
    }

    private Visitor admin() throws Exception {
        Visitor v = new Visitor(mvc);
        signIn(v, ADMIN_EMAIL, ADMIN_PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.admin").value(true));
        return v;
    }

    private static JsonNode json(ResultActions answer) throws Exception {
        return Visitor.JSON.readTree(answer.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private long id(String email) {
        return users.byEmail(email).orElseThrow().id();
    }

    /** Oldest first. */
    private List<String> actions(String email) {
        return jdbc.sql("SELECT l.action FROM admin_log l JOIN app_user u ON u.id = l.admin_id WHERE u.email = ? ORDER BY l.id")
            .param(email).query(String.class).list();
    }

    private int lines() {
        return jdbc.sql("SELECT COUNT(*) FROM admin_log").query(Integer.class).single();
    }

    /** The server starting with these settings. */
    private void start(String email, String password) {
        start(email, password, adminLog);
    }

    private void start(String email, String password, AdminLog log) {
        new AdminAccount(users, log, encoder, transaction, events, email, password).afterSingletonsInstantiated();
    }

    /** Writes the line, then fails. */
    private AdminLog brokenLog() {
        AdminLog broken = mock(AdminLog.class);
        doAnswer(call -> {
            adminLog.add(call.getArgument(0), call.getArgument(1));
            throw new DataAccessResourceFailureException("made up");
        }).when(broken).add(anyLong(), any());
        return broken;
    }

    // ---- the journey ----

    @Test void the_admin_signs_in_reads_the_log_and_signs_out(CapturedOutput output) throws Exception {
        int before = actions(ADMIN_EMAIL).size();
        OffsetDateTime start = OffsetDateTime.now().minusMinutes(1);
        Visitor admin = new Visitor(mvc);
        admin.send(get("/api/v1/session")).andExpect(jsonPath("$.admin").value(false)).andExpect(jsonPath("$.email").doesNotExist());
        signIn(admin, ADMIN_EMAIL, "not the password").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.reason").value("WRONG_PASSWORD"));
        signIn(admin, ADMIN_EMAIL.toUpperCase(Locale.ROOT), ADMIN_PASSWORD).andExpect(status().isOk());
        admin.send(get("/api/v1/session")).andExpect(jsonPath("$.admin").value(true)).andExpect(jsonPath("$.email").value(ADMIN_EMAIL));
        JsonNode newest = json(admin.send(get(LOG))).get("entries").get(0);
        assertEquals("SIGNED_IN", newest.get("action").asString());
        assertEquals(ADMIN_EMAIL, newest.get("who").asString());
        OffsetDateTime at = OffsetDateTime.parse(newest.get("doneAt").asString());
        assertTrue(at.isAfter(start) && Duration.between(start, at).toMinutes() < 5, "Wrong time: " + at);

        admin.send(delete("/api/v1/session")).andExpect(status().isNoContent());
        admin.send(get(LOG)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.reason").value("SIGNED_OUT"));
        admin.send(delete("/api/v1/session")).andExpect(status().isNoContent());   // a second click logs nothing
        List<String> all = actions(ADMIN_EMAIL);
        assertEquals("ACCOUNT_MADE", all.get(0));
        assertEquals(List.of("SIGNED_IN", "SIGNED_OUT"), all.subList(before, all.size()));
        assertFalse(output.getAll().contains(ADMIN_EMAIL) || output.getAll().contains(ADMIN_PASSWORD), "Something private is in the server's log");
    }

    @Test void what_normal_people_do_is_not_in_the_admin_log() throws Exception {
        int before = lines();
        Visitor v = Visitor.signedUp(mvc, MAIL, newEmail());
        v.send(delete("/api/v1/session")).andExpect(status().isNoContent());
        assertEquals(before, lines());
    }

    // ---- only the admin ----

    /** Goes through every admin address, so one that is added later cannot be forgotten. */
    @Test void every_admin_address_refuses_a_guest_and_a_normal_user() throws Exception {
        Visitor guest = new Visitor(mvc), user = Visitor.signedUp(mvc, MAIL, newEmail());
        int tried = 0;
        for (var mapping : requestMappingHandlerMapping.getHandlerMethods().entrySet())
            for (String path : mapping.getKey().getPatternValues()) for (var method : mapping.getKey().getMethodsCondition().getMethods()) {
                if (!mapping.getValue().getBeanType().getSimpleName().contains("Admin") && !path.contains("admin")) continue;
                HttpMethod m = HttpMethod.valueOf(method.name());
                String asked = path.replaceAll("\\{[^}]+}", "1");
                guest.send(request(m, asked)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.reason").value("SIGNED_OUT"));
                user.send(request(m, asked)).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("NOT_ADMIN"));
                tried++;
            }
        assertTrue(tried >= 1);
        for (String path : List.of("/api/v1/admin", "/api/v1/admin/nothing")) {
            user.send(get(path)).andExpect(status().isForbidden());
            admin().send(get(path)).andExpect(status().isNotFound());
        }
    }

    @Test void saying_that_i_am_the_admin_changes_nothing() throws Exception {
        String email = newEmail();
        Visitor v = new Visitor(mvc);
        v.send(post("/api/v1/account/code"), "email", email, "language", "en").andExpect(status().isAccepted());
        v.send(post("/api/v1/account?admin=true").header("X-Admin", "true"), "email", email, "code", Visitor.codeIn(Visitor.mail(MAIL, email, 0)),
            "password", PASSWORD, "admin", true, "role", "ADMIN").andExpect(status().isCreated()).andExpect(jsonPath("$.admin").value(false));
        v.send(post("/api/v1/session"), "email", email, "password", PASSWORD, "admin", true).andExpect(jsonPath("$.admin").value(false));
        v.send(get(LOG + "?admin=true").header("X-Admin", "true")).andExpect(status().isForbidden());
        // Nobody becomes the admin by signing up with the address, whatever the code.
        v.send(post("/api/v1/account"), "email", ADMIN_EMAIL, "code", "000000", "password", PASSWORD).andExpect(status().isBadRequest());
        v.send(put("/api/v1/password"), "email", ADMIN_EMAIL, "code", "000000", "password", PASSWORD).andExpect(status().isBadRequest());
        admin();
    }

    @Test void the_admin_account_cannot_be_deleted() throws Exception {
        Visitor admin = admin();
        int before = lines();
        admin.send(post("/api/v1/me/delete"), "password", ADMIN_PASSWORD).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("ADMIN_STAYS"));
        admin.send(get(LOG)).andExpect(status().isOk());
        assertEquals(before, lines());
    }

    // ---- the log ----

    @Test void the_api_account_can_add_to_the_log_but_not_change_or_empty_it() throws Exception {
        admin();
        long id = id(ADMIN_EMAIL);
        String before = jdbc.sql("SELECT * FROM admin_log ORDER BY id").query().listOfRows().toString();
        for (String sql : List.of("UPDATE admin_log SET action = 'SIGNED_OUT'", "UPDATE admin_log SET done_at = SYSTIMESTAMP", "DELETE FROM admin_log",
            "TRUNCATE TABLE admin_log", "DROP TABLE admin_log", "INSERT INTO admin_log (admin_id, action, done_at) VALUES (" + id + ", 'SIGNED_IN', SYSTIMESTAMP - 1)",
            "INSERT INTO admin_log (admin_id, action) VALUES (" + id + ", 'NONSENSE')", "INSERT INTO admin_log (admin_id, action) VALUES (-1, 'SIGNED_IN')",
            "DELETE FROM app_user WHERE id = " + id))
            assertThrows(DataAccessException.class, () -> jdbc.sql(sql).update(), sql);
        assertEquals(before, jdbc.sql("SELECT * FROM admin_log ORDER BY id").query().listOfRows().toString());
    }

    @Test void a_line_is_only_written_together_with_its_change() throws Exception {
        long id = id(ADMIN_EMAIL);
        assertThrows(IllegalTransactionStateException.class, () -> adminLog.add(id, Action.SIGNED_IN));

        int before = lines();
        String made = newEmail(), changed = newEmail();
        Visitor v = Visitor.signedUp(mvc, MAIL, changed);
        String hash = users.byEmail(changed).orElseThrow().passwordHash();
        assertThrows(DataAccessException.class, () -> start(made, OTHER, brokenLog()));
        assertTrue(users.byEmail(made).isEmpty(), "Made without a line in the log");
        assertThrows(DataAccessException.class, () -> start(changed, OTHER, brokenLog()));
        assertEquals(hash, users.byEmail(changed).orElseThrow().passwordHash(), "Changed without a line in the log");
        v.send(get("/api/v1/session")).andExpect(jsonPath("$.email").value(changed));

        ReflectionTestUtils.setField(accounts, "adminLog", brokenLog());
        try {
            Visitor unlogged = new Visitor(mvc);
            signIn(unlogged, ADMIN_EMAIL, ADMIN_PASSWORD).andExpect(status().isServiceUnavailable());
            unlogged.send(get(LOG)).andExpect(status().isUnauthorized());
        } finally {
            ReflectionTestUtils.setField(accounts, "adminLog", adminLog);
        }
        assertEquals(before, lines(), "A line was left without its change");
    }

    @Test void a_long_log_comes_in_pages_newest_first_and_uses_the_index() throws Exception {
        Visitor admin = admin();
        jdbc.sql("INSERT INTO admin_log (admin_id, action) SELECT ?, 'SIGNED_OUT' FROM dual CONNECT BY LEVEL <= 20000").param(id(ADMIN_EMAIL)).update();
        int all = lines(), size = 50;
        long smallest = jdbc.sql("SELECT MIN(id) FROM (SELECT id FROM admin_log ORDER BY id FETCH FIRST 120 ROWS ONLY)").query(Long.class).single();
        long before = jdbc.sql("SELECT MAX(id) FROM (SELECT id FROM admin_log ORDER BY id FETCH FIRST 120 ROWS ONLY)").query(Long.class).single() + 1;
        List<Long> seen = new ArrayList<>();
        for (int expected : new int[] {size, size, 20}) {
            JsonNode page = json(admin.send(get(LOG + "?before=" + before)));
            assertEquals(expected, page.get("entries").size());
            assertEquals(expected == size, page.get("more").asBoolean());
            for (JsonNode e : page.get("entries")) seen.add(e.get("id").asLong());
            before = seen.get(seen.size() - 1);
        }
        assertEquals(seen.stream().distinct().sorted((a, b) -> Long.compare(b, a)).toList(), seen);
        assertEquals(smallest, before);
        assertEquals(size, json(admin.send(get(LOG))).get("entries").size());
        assertTrue(all > 20000);

        // The very query the page uses, with a number as large as for the first page.
        String query = String.valueOf(ReflectionTestUtils.getField(AdminLog.class, "PAGE_QUERY"));
        jdbc.sql("EXPLAIN PLAN SET STATEMENT_ID = 'log' FOR " + query.replace("?", String.valueOf(Long.MAX_VALUE))).update();
        List<String> plan = jdbc.sql("SELECT operation || ' ' || options || ' ' || object_name FROM plan_table WHERE statement_id = 'log'").query(String.class).list();
        assertTrue(plan.stream().anyMatch(p -> p.contains("INDEX RANGE SCAN") && p.contains("ADMIN_LOG_PK")), plan.toString());
        assertTrue(plan.stream().noneMatch(p -> p.contains("FULL") && p.contains("ADMIN_LOG")), plan.toString());
    }

    @Test void a_bad_page_number_gets_a_short_4xx() throws Exception {
        Visitor admin = admin();
        for (String bad : List.of("x", "1 OR 1=1", "'; DROP TABLE admin_log; --", "99999999999999999999", "1.5"))
            admin.send(get(LOG).param("before", bad)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        for (String none : List.of("0", "-1")) admin.send(get(LOG).param("before", none)).andExpect(status().isOk()).andExpect(jsonPath("$.entries").isEmpty());
    }

    // ---- the settings at start-up ----

    @Test void starting_again_changes_nothing_and_a_new_password_ends_the_old_one(CapturedOutput output) throws Exception {
        String email = newEmail();
        start(email, PASSWORD);
        String hash = users.byEmail(email).orElseThrow().passwordHash();
        assertTrue(hash.startsWith("{bcrypt}"));
        start(email.toUpperCase(Locale.ROOT), PASSWORD);
        assertEquals(hash, users.byEmail(email).orElseThrow().passwordHash());
        assertEquals(List.of("ACCOUNT_MADE"), actions(email));

        Visitor v = new Visitor(mvc);
        signIn(v, email, PASSWORD).andExpect(status().isOk());
        start(email, OTHER);
        v.send(get("/api/v1/session")).andExpect(jsonPath("$.email").doesNotExist());
        signIn(v, email, PASSWORD).andExpect(status().isUnauthorized());
        signIn(v, email, OTHER).andExpect(status().isOk());
        assertEquals(List.of("ACCOUNT_MADE", "PASSWORD_SET"), actions(email));
        assertFalse(output.getAll().contains(email) || output.getAll().contains(PASSWORD) || output.getAll().contains(OTHER));
    }

    /** ADMIN_EMAIL is changed to an address somebody already signed up with: that person must not become the admin. */
    @Test void a_person_who_already_had_the_admins_address_is_locked_out() throws Exception {
        String email = newEmail();
        Visitor person = Visitor.signedUp(mvc, MAIL, email);
        start(email, OTHER);
        person.send(get("/api/v1/session")).andExpect(jsonPath("$.email").doesNotExist());
        signIn(person, email, PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test void two_copies_starting_together_make_one_admin() throws Exception {
        String email = newEmail();
        together(4, () -> {
            start(email, PASSWORD);
            return true;
        });
        assertEquals(List.of("ACCOUNT_MADE"), actions(email));
    }

    @Test void a_missing_or_weak_setting_stops_the_start_and_is_not_repeated() {
        for (String weak : List.of("", "short", "password123", "x".repeat(20), "ම".repeat(30))) {
            var e = assertThrows(IllegalStateException.class, () -> start(newEmail(), weak));
            assertTrue(e.getMessage().contains("ADMIN_PASSWORD") && (weak.isEmpty() || !e.getMessage().contains(weak)), e.getMessage());
        }
        for (String bad : List.of("", "admin", "admin@localhost"))
            assertTrue(assertThrows(IllegalStateException.class, () -> start(bad, PASSWORD)).getMessage().contains("ADMIN_EMAIL"));
    }
}
