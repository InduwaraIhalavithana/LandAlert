package lk.warnings.report;

import lk.warnings.Visitor;
import lk.warnings.report.ReportService.Spot;
import lk.warnings.report.SampleData.Loaded;
import lk.warnings.report.SampleData.Stop;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The sample data goes through the real rules, into the same database as the other tests. Their left-over accounts are deleted first.
 * Loading takes some seconds, so tests that change nothing share one: {@code whole} is null when the next one must load again.
 */
class SampleDataTest extends ReportSteps {
    private static final String PASSWORD = "sample " + System.nanoTime();
    @Autowired ReportBoard board;

    private static Loaded whole;

    @BeforeEach void no_real_accounts_but_the_admin() {
        // AdminTest starts the site with other admins too, and an account with lines in the log cannot be deleted.
        owner().sql("DELETE FROM admin_log WHERE admin_id IN (SELECT id FROM app_user WHERE email <> ?)").param(ADMIN_EMAIL).update();
        owner().sql("DELETE FROM app_user WHERE sample = 0 AND email <> ?").param(ADMIN_EMAIL).update();
    }

    @AfterAll static void the_other_tests_find_none_of_it() {
        owner().sql("DELETE FROM report WHERE sample = 1").update();
        owner().sql("DELETE FROM app_user WHERE sample = 1").update();
    }

    private interface Work { void with(SampleData data); }

    /** As the program does it: one connection of the owner, all or nothing. */
    private void change(Work work) {
        var database = SampleData.database(ownerDatabase().getUrl(), ownerDatabase().getPassword());
        try {
            new TransactionTemplate(new DataSourceTransactionManager(database)).executeWithoutResult(t -> work.with(new SampleData(database, areas, " " + ADMIN_EMAIL.toUpperCase())));
        } finally {
            database.destroy();
        }
    }

    private Loaded load() {
        List<Loaded> result = new ArrayList<>();
        change(d -> result.add(d.load(PASSWORD)));
        board.changed();
        return whole = result.get(0);
    }

    private Loaded loaded() {
        return whole == null ? load() : whole;
    }

    private void remove() {
        whole = null;
        change(SampleData::remove);
        board.changed();
    }

    private static int count(String what) {
        return owner().sql("SELECT COUNT(*) FROM " + what).query(Integer.class).single();
    }

    private List<JsonNode> samples() throws Exception {
        List<JsonNode> found = new ArrayList<>();
        for (JsonNode r : json(mvc.perform(get(ALL)).andExpect(status().isOk())).get("reports")) if (r.get("sample").asBoolean()) found.add(r);
        return found;
    }

    private Visitor signedIn(String email) throws Exception {
        Visitor v = new Visitor(mvc);
        v.send(MockMvcRequestBuilders.post("/api/v1/session"), "email", email, "password", PASSWORD).andExpect(status().isOk());
        return v;
    }

    @Test void it_holds_everything_a_demo_needs() throws Exception {
        Loaded loaded = loaded();
        assertEquals(SampleWorld.PEOPLE, loaded.people());
        assertTrue(loaded.places() > 700 && loaded.warnings() > 500, loaded.toString());
        List<JsonNode> all = samples();
        assertEquals(loaded.active(), all.size());
        assertTrue(all.size() > 200 && all.size() < 350, "On the map: " + all.size());

        Set<String> kinds = new HashSet<>(), districts = new HashSet<>(), busy = new HashSet<>();
        int border = 0;
        for (JsonNode r : all) {
            kinds.add(r.get("type").asString());
            kinds.add(r.get("state").asString());
            for (JsonNode a : r.get("areas")) { districts.add(a.asString().substring(0, 5)); busy.add(a.asString()); }
            if (r.get("areas").size() == 2) border++;
            assertTrue(Duration.between(Instant.parse(r.get("postedAt").asString()), Instant.now()).toHours() < 24, r.toString());
        }
        assertEquals(Set.of("FLOOD", "LANDSLIDE", "ROAD", "ACCIDENT", "TREE", "BUILDING", "POWER", "NEW", "CONFIRMED", "DISPUTED", "CLEARED"), kinds);
        assertEquals(25, districts.size());
        assertTrue(busy.size() < 200, "Some areas must have none, to see that page too");
        assertTrue(border >= 1);
        assertTrue(count("report WHERE sample = 1 AND ends_at < SYSTIMESTAMP AND hidden_at IS NULL") > 100);
        assertTrue(count("report WHERE sample = 1 AND hidden_reason = 'MISTAKE'") > 5);
        assertTrue(count("report WHERE sample = 1 AND flagged_at IS NOT NULL AND ends_at > SYSTIMESTAMP") > 5);
        assertEquals(1, count("(SELECT user_id FROM strike GROUP BY user_id HAVING COUNT(*) >= 3)"));
        assertEquals(0, count("report WHERE sample = 1 AND admin_told_at IS NULL AND hidden_at IS NULL AND (flagged_at IS NOT NULL OR disputed_at IS NOT NULL)"));
        // The next cleaning up, every hour, takes nothing of it away.
        repository.removeOld();
        assertEquals(loaded.warnings(), count("report WHERE sample = 1"));
    }

    /** The database gets every limit wrong if the plan does: nobody is at two places too often. */
    @Test void nobody_does_more_than_the_site_allows() {
        loaded();
        assertEquals(0, count("report a JOIN report b ON b.user_id = a.user_id AND b.id <> a.id AND ABS(EXTRACT(DAY FROM (a.posted_at - b.posted_at) * 1440)) < 10 WHERE a.sample = 1"));
        assertEquals(0, count("""
            (SELECT a.id FROM report a JOIN report b ON b.user_id = a.user_id AND b.posted_at <= a.posted_at AND b.posted_at > a.posted_at - INTERVAL '1' DAY
             WHERE a.sample = 1 GROUP BY a.id HAVING COUNT(*) > 3)"""));
        assertEquals(0, count("(SELECT user_id FROM place GROUP BY user_id HAVING COUNT(*) > 5)"));
        assertEquals(0, count("report WHERE sample = 1 AND (posted_at > SYSTIMESTAMP OR confirmed_at < posted_at OR ends_at <= posted_at)"));
        assertEquals(0, count("report r JOIN app_user u ON u.id = r.user_id WHERE r.sample = 1 AND r.posted_at < u.created_at"));
    }

    @Test void one_is_just_inside_and_one_just_outside_3_km_of_a_saved_place() throws Exception {
        loaded();
        Visitor v = signedIn(SampleWorld.MAIN);
        JsonNode home = json(v.send(get("/api/v1/me/places")).andExpect(jsonPath("$[0].reach").value("3"))).get(0);
        Spot at = new Spot(home.get("latitude").asDouble(), home.get("longitude").asDouble());
        double inside = 0, outside = 9999;
        for (JsonNode r : samples()) {
            if (!r.get("state").asString().equals("CONFIRMED")) continue;
            double metres = ReportService.metres(at, new Spot(r.get("latitude").asDouble(), r.get("longitude").asDouble()));
            if (metres <= 3000) inside = Math.max(inside, metres); else outside = Math.min(outside, metres);
        }
        assertTrue(inside > 2900 && outside < 3100, inside + " and " + outside);
    }

    @Test void the_named_people_can_sign_in_and_show_each_case() throws Exception {
        loaded();
        whole = null;
        Visitor main = signedIn(SampleWorld.MAIN), newcomer = signedIn(SampleWorld.NEW), blocked = signedIn(SampleWorld.BLOCKED);
        JsonNode own = json(main.send(get(MINE)).andExpect(jsonPath("$.length()").value(1)));
        newcomer.send(get(VOTES)).andExpect(jsonPath("$[0].counts").value(false));
        blocked.send(get("/api/v1/me/strikes")).andExpect(jsonPath("$.blocked").value(true)).andExpect(jsonPath("$.strikes.length()").value(3));
        main.send(delete(MINE + "/" + own.get(0).get("id").asLong())).andExpect(status().isNoContent());
        // What a sample person posts by hand is a sample too, also when the account is gone.
        limits.clear("report-pause", String.valueOf(id(SampleWorld.MAIN)));
        Spot spot = new Spot(6.4, 81.3);
        long mine = posted(post(main, "TREE", spot));
        assertTrue(seen(mine).get("sample").asBoolean());
        confirm(mine, 1);
        main.send(MockMvcRequestBuilders.post("/api/v1/me/delete"), "password", PASSWORD).andExpect(status().isNoContent());
        assertTrue(seen(mine).get("sample").asBoolean());
    }

    private long id(String email) {
        return jdbc.sql("SELECT id FROM app_user WHERE email = ?").param(email).query(Long.class).single();
    }

    @Test void loading_again_gives_the_same_with_fresh_times_and_ends_the_old_sessions() throws Exception {
        Loaded first = loaded();
        Visitor old = signedIn(SampleWorld.MAIN);
        owner().sql("UPDATE report SET posted_at = posted_at - INTERVAL '2' DAY, ends_at = ends_at - INTERVAL '2' DAY WHERE sample = 1").update();
        board.changed();
        assertEquals(0, samples().size());
        assertEquals(first, load());
        assertEquals(first.active(), samples().size());
        old.send(get("/api/v1/me/places")).andExpect(status().isUnauthorized());
    }

    @Test void it_refuses_when_there_is_a_real_account_and_changes_nothing() throws Exception {
        loaded();
        List<Map<String, Object>> before = owner().sql("SELECT id, ends_at FROM report WHERE sample = 1 ORDER BY id").query().listOfRows();
        person();
        String why = assertThrows(Stop.class, this::load).getMessage();
        assertEquals("This database has 1 real account(s), so no sample data goes in.", why);
        assertEquals(before.size(), count("report WHERE sample = 1"));
        assertEquals(before.stream().map(r -> r.get("ID")).toList(),
            owner().sql("SELECT id FROM report WHERE sample = 1 ORDER BY id").query().listOfRows().stream().map(r -> r.get("ID")).toList());
    }

    @Test void removing_leaves_everything_real_alone() throws Exception {
        loaded();
        Person real = voter();
        long theirs = posted(post(real.browser(), "FLOOD", new Spot(6.4, 81.3)));
        assertFalse(seen(theirs).get("sample").asBoolean());
        remove();
        assertEquals(0, samples().size());
        assertEquals(0, count("app_user WHERE sample = 1") + count("report WHERE sample = 1"));
        assertNotNull(seen(theirs));
        real.browser().send(get(MINE)).andExpect(jsonPath("$[0].id").value(theirs));
        assertEquals(1, count("app_user WHERE email = '" + ADMIN_EMAIL + "'"));
    }

    @Test void a_failure_halfway_keeps_the_old_ones() {
        loaded();
        List<Long> before = owner().sql("SELECT id FROM report WHERE sample = 1 ORDER BY id").query(Long.class).list();
        assertThrows(IllegalStateException.class, () -> change(d -> {
            d.load(PASSWORD);
            throw new IllegalStateException("the power went");
        }));
        assertEquals(before, owner().sql("SELECT id FROM report WHERE sample = 1 ORDER BY id").query(Long.class).list());
    }

    @Test void a_warning_that_already_stands_there_is_no_problem() throws Exception {
        loaded();
        JsonNode one = samples().get(0);
        remove();
        Person someone = voter();
        long there = posted(post(someone.browser(), one.get("type").asString(), new Spot(one.get("latitude").asDouble(), one.get("longitude").asDouble())));
        confirm(there, 1);
        owner().sql("DELETE FROM app_user WHERE email <> ?").param(ADMIN_EMAIL).update();   // the warning stays, without the person
        load();
        assertNotNull(seen(there));
        assertFalse(seen(there).get("sample").asBoolean());
        owner().sql("DELETE FROM report WHERE id = ?").param(there).update();
    }

    /** Otherwise a hole in the site could mark real warnings as samples, or make an account look old enough to vote. */
    @Test void the_site_itself_cannot_choose_the_mark_or_the_age() {
        for (String sql : List.of("INSERT INTO app_user (email, password_hash, sample) VALUES ('x@example.com', 'x', 1)",
            "INSERT INTO app_user (email, password_hash, created_at) VALUES ('x@example.com', 'x', SYSTIMESTAMP - 9)",
            "UPDATE app_user SET sample = 1", "UPDATE report SET sample = 0")) {
            String why = String.valueOf(assertThrows(DataAccessException.class, () -> jdbc.sql(sql).update(), sql).getMostSpecificCause().getMessage());
            assertTrue(why.contains("ORA-01031") || why.contains("ORA-41900"), sql + ": " + why);
        }
    }

    @Test void a_short_password_is_refused() {
        assertThrows(Stop.class, () -> change(d -> d.load("short")));
    }

    /** Every town in the file is on land, and all 25 districts have enough people to confirm things. */
    @Test void the_plan_covers_the_country() {
        SampleWorld world = new SampleWorld(areas);
        assertEquals(world.stories, new SampleWorld(areas).stories, "The same each time");
        for (var s : world.stories) assertTrue(areas.covers(s.spot().latitude(), s.spot().longitude()), s.toString());
        assertEquals(world.people.size(), world.people.stream().map(SampleWorld.Person::email).distinct().count());
        assertTrue(world.people.stream().allMatch(p -> p.email().endsWith("@example.com")));
    }
}
