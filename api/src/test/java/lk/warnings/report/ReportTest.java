package lk.warnings.report;

import lk.warnings.OracleTest;
import lk.warnings.Visitor;
import lk.warnings.division.AreaFinder;
import lk.warnings.limit.Limits;
import lk.warnings.report.ReportService.Spot;
import lk.warnings.web.Refused;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static lk.warnings.Visitor.PASSWORD;
import static lk.warnings.Visitor.newEmail;
import static lk.warnings.Visitor.together;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(OutputCaptureExtension.class)
class ReportTest extends OracleTest {
    private static final String MINE = "/api/v1/me/reports", ALL = "/api/v1/reports";
    /** One degree of latitude, in metres. */
    private static final double DEGREE = 111_195;
    private static final AtomicInteger NEXT = new AtomicInteger();

    private record Person(Visitor browser, long id) {}

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired AreaFinder areas;
    @Autowired Limits limits;
    @Autowired ReportService service;
    @Autowired ReportRepository repository;
    @Autowired TransactionTemplate transaction;

    // ---- small steps ----

    private Person person() throws Exception {
        String email = newEmail();
        Visitor v = Visitor.signedUp(mvc, MAIL, email);
        return new Person(v, jdbc.sql("SELECT id FROM app_user WHERE email = ?").param(email).query(Long.class).single());
    }

    /** A place inland, more than 3 km from that of every other test, because all of them share one database. */
    private static Spot fresh() {
        int n = NEXT.getAndIncrement();
        return new Spot(7.2 + n / 20 * 0.03, 80.3 + n % 20 * 0.03);
    }

    private static Spot north(Spot from, double metres) {
        return new Spot(from.latitude() + metres / DEGREE, from.longitude());
    }

    private static ResultActions post(Visitor v, String type, Spot pin, Spot me, long... different) throws Exception {
        return v.send(MockMvcRequestBuilders.post(MINE), "type", type, "latitude", pin.latitude(),
            "longitude", pin.longitude(), "myLatitude", me.latitude(), "myLongitude", me.longitude(), "different", different);
    }

    private static ResultActions post(Visitor v, String type, Spot pin) throws Exception {
        return post(v, type, pin, pin);
    }

    private static JsonNode json(ResultActions answer) throws Exception {
        return Visitor.JSON.readTree(answer.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static long posted(ResultActions answer) throws Exception {
        return json(answer.andExpect(status().isCreated())).get("id").asLong();
    }

    /** As if ten minutes had passed since the last post. */
    private void pauseIsOver(Person p) {
        limits.clear("report-pause", String.valueOf(p.id()));
    }

    /** What a guest sees of this report, or null. */
    private JsonNode seen(long id) throws Exception {
        for (JsonNode r : json(mvc.perform(get(ALL)).andExpect(status().isOk())).get("reports")) if (r.get("id").asLong() == id) return r;
        return null;
    }

    private int rows(long id) {
        return jdbc.sql("SELECT (SELECT COUNT(*) FROM report WHERE id = ?) + (SELECT COUNT(*) FROM report_area WHERE report_id = ?) FROM dual")
            .params(id, id).query(Integer.class).single();
    }

    /** Votes come in the next step, so until then the owner of the tables writes what a vote would. */
    private void confirmed(long id) {
        assertEquals(1, owner().sql("UPDATE report SET confirmations = 1, last_confirmed_at = SYSTIMESTAMP WHERE id = ?").param(id).update());
    }

    private void ended(long id, int hoursAgo) {
        assertEquals(1, owner().sql("""
            UPDATE report SET posted_at = SYSTIMESTAMP - INTERVAL '3' DAY, ends_at = SYSTIMESTAMP - NUMTODSINTERVAL(?, 'HOUR') WHERE id = ?""")
            .params(hoursAgo, id).update());
    }

    private Visitor copy(Visitor v) throws Exception {
        Visitor same = new Visitor(mvc);
        same.cookies.putAll(v.cookies);
        return same;
    }

    // ---- posting and reading ----

    @Test void a_post_is_seen_by_everyone_at_once_and_never_says_who_made_it() throws Exception {
        Person p = person();
        Spot pin = fresh();
        long id = posted(post(p.browser(), "FLOOD", pin, north(pin, 1500)));
        JsonNode r = seen(id);
        assertEquals(List.of("id", "type", "latitude", "longitude", "areas", "state", "confirmations", "postedAt", "lastConfirmedAt", "endsAt"),
            List.copyOf(r.propertyNames()), "A new field here is seen by everyone");
        assertEquals("FLOOD", r.get("type").asString());
        assertEquals("NEW", r.get("state").asString());
        assertEquals(areas.at(pin.latitude(), pin.longitude()).get(0), r.get("areas").get(0).asString());
        assertEquals(pin.latitude(), r.get("latitude").asDouble(), 0.00006);
        assertEquals(0, r.get("confirmations").asInt());
        assertTrue(r.get("lastConfirmedAt").isNull());
        p.browser().send(get(MINE)).andExpect(status().isOk()).andExpect(jsonPath("$[*].id", contains((int) id)));
        person().browser().send(get(MINE)).andExpect(content().json("[]"));
    }

    /** Section 5 of the requirements, typed again here on purpose. */
    @Test void each_type_ends_after_its_own_time_and_has_its_own_distance() throws Exception {
        Map<String, List<Integer>> right = Map.of("FLOOD", List.of(300, 6), "LANDSLIDE", List.of(300, 6), "ROAD", List.of(300, 6), "TREE", List.of(300, 6),
            "BUILDING", List.of(300, 6), "ACCIDENT", List.of(300, 3), "POWER", List.of(1000, 3));
        assertEquals(right.keySet(), Arrays.stream(Report.Type.values()).map(Enum::name).collect(Collectors.toSet()));
        for (var type : right.entrySet()) {
            Person first = person(), second = person();
            Spot pin = fresh();
            int metres = type.getValue().get(0);
            JsonNode r = seen(posted(post(first.browser(), type.getKey(), pin)));
            assertEquals(Duration.ofHours(type.getValue().get(1)), Duration.between(Instant.parse(r.get("postedAt").asString()), Instant.parse(r.get("endsAt").asString())));
            // 15 m to either side, because a pin is kept to about 10 m.
            post(second.browser(), type.getKey(), north(pin, metres - 15)).andExpect(status().isConflict());
            post(second.browser(), type.getKey(), north(pin, metres + 15)).andExpect(status().isCreated());
        }
    }

    @Test void confirmed_ones_come_first_and_then_the_newest() throws Exception {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 3; i++) ids.add(posted(post(person().browser(), "TREE", fresh())));
        owner().sql("UPDATE report SET confirmations = 3, confirmed_at = SYSTIMESTAMP, last_confirmed_at = SYSTIMESTAMP WHERE id = ?").param(ids.get(1)).update();
        List<Long> order = repository.active().stream().map(Report::id).filter(ids::contains).toList();
        assertEquals(List.of(ids.get(1), ids.get(2), ids.get(0)), order);
    }

    @Test void a_report_where_two_areas_overlap_has_both() throws Exception {
        Spot spot = null;
        for (double lat = 7.3; lat < 7.5 && spot == null; lat += 0.001) for (double lng = 81.7; lng < 81.9 && spot == null; lng += 0.001)
            if (areas.at(lat, lng).equals(List.of("LK-5221", "LK-5224"))) spot = new Spot(lat, lng);
        assertNotNull(spot);
        JsonNode r = seen(posted(post(person().browser(), "ROAD", spot)));
        assertEquals(List.of("LK-5221", "LK-5224"), List.of(r.get("areas").get(0).asString(), r.get("areas").get(1).asString()));
    }

    @Test void an_ended_report_is_gone_for_everyone_and_deleted_a_day_later() throws Exception {
        Person p = person();
        Spot pin = fresh();
        long id = posted(post(p.browser(), "FLOOD", pin));
        ended(id, 23);
        assertTrue(repository.active().stream().noneMatch(r -> r.id() == id));
        p.browser().send(get(MINE)).andExpect(content().json("[]"));
        p.browser().send(delete(MINE + "/" + id)).andExpect(status().isNotFound());
        posted(post(person().browser(), "FLOOD", pin));   // no longer in the way of a new one
        service.removeOld();
        assertEquals(2, rows(id));
        ended(id, 25);
        service.removeOld();
        assertEquals(0, rows(id));
    }

    // ---- near me ----

    @Test void only_something_nearby_can_be_posted() throws Exception {
        Person p = person();
        Spot pin = fresh();
        for (Spot far : List.of(north(pin, 2010), north(pin, -2010), new Spot(pin.latitude(), pin.longitude() + 0.02), new Spot(0, 0),
            new Spot(pin.longitude(), pin.latitude()), new Spot(1e300, 1e300)))
            post(p.browser(), "FLOOD", pin, far).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("TOO_FAR"));
        for (String odd : List.of("NaN", "Infinity"))
            p.browser().send(MockMvcRequestBuilders.post(MINE), "type", "FLOOD", "latitude", pin.latitude(),
                "longitude", pin.longitude(), "myLatitude", odd, "myLongitude", odd).andExpect(status().is4xxClientError());
        p.browser().send(get(MINE)).andExpect(content().json("[]"));
        posted(post(p.browser(), "FLOOD", pin, north(pin, 1990)));
    }

    @Test void where_the_person_is_is_not_stored_answered_or_logged(CapturedOutput log) throws Exception {
        Person p = person();
        Spot pin = fresh(), me = new Spot(pin.latitude() + 0.004321, pin.longitude() + 0.005678), far = new Spot(me.latitude() + 0.05, me.longitude());
        String refused = post(p.browser(), "FLOOD", pin, far).andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();
        var made = post(p.browser(), "FLOOD", pin, me);
        long id = posted(made);
        String again = post(person().browser(), "FLOOD", pin, me).andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
        String row = String.valueOf(jdbc.sql("SELECT * FROM report WHERE id = ?").param(id).query().singleRow());
        for (String text : List.of(refused, made.andReturn().getResponse().getContentAsString(), again, row, seen(id).toString(), log.getAll()))
            for (double secret : List.of(me.latitude(), me.longitude(), far.latitude()))
                assertFalse(text.contains(String.valueOf(secret).substring(0, 6)), "Where the person is, is in: " + text.substring(0, Math.min(300, text.length())));
    }

    // ---- is it this one? ----

    @Test void the_same_close_by_is_asked_about_until_the_person_says_it_is_something_else() throws Exception {
        Spot pin = fresh();
        long first = posted(post(person().browser(), "FLOOD", pin));
        Person p = person();
        Spot close = north(pin, 200);
        post(p.browser(), "FLOOD", close).andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("SAME_NEARBY"))
            .andExpect(jsonPath("$.near", contains((int) first)));
        post(p.browser(), "FLOOD", close, close, first + 1_000_000).andExpect(status().isConflict());
        long second = posted(post(p.browser(), "FLOOD", close, close, first));   // being asked did not count as a post
        // The nearest one is asked about first, and saying no to one does not say no to the other.
        Visitor third = person().browser();
        post(third, "FLOOD", close).andExpect(jsonPath("$.near", contains((int) second, (int) first)));
        post(third, "FLOOD", close, close, second).andExpect(jsonPath("$.near", contains((int) first)));
        posted(post(third, "TREE", close));   // another type is something else
    }

    @Test void of_eight_people_posting_the_same_at_once_one_makes_it_and_seven_are_asked() throws Exception {
        Spot pin = fresh();
        List<Visitor> people = new ArrayList<>();
        for (int i = 0; i < 8; i++) people.add(person().browser());
        AtomicInteger next = new AtomicInteger();
        List<Integer> answers = together(8, () -> post(people.get(next.getAndIncrement()), "ACCIDENT", pin).andReturn().getResponse().getStatus());
        assertEquals(List.of(201, 409, 409, 409, 409, 409, 409, 409), answers.stream().sorted().toList());
    }

    // ---- limits ----

    @Test void one_post_every_ten_minutes_and_three_a_day() throws Exception {
        Person p = person();
        long first = posted(post(p.browser(), "FLOOD", fresh()));
        var early = post(p.browser(), "TREE", fresh()).andExpect(status().isTooManyRequests()).andReturn().getResponse();
        assertTrue(Integer.parseInt(early.getHeader("Retry-After")) > 590 && Integer.parseInt(early.getHeader("Retry-After")) <= 600, early.getHeader("Retry-After"));
        // Deleting a post does not give a new one.
        p.browser().send(delete(MINE + "/" + first)).andExpect(status().isNoContent());
        post(p.browser(), "TREE", fresh()).andExpect(status().isTooManyRequests());
        for (int i = 0; i < 2; i++) {
            pauseIsOver(p);
            posted(post(p.browser(), "TREE", fresh()));
        }
        pauseIsOver(p);
        var full = post(p.browser(), "TREE", fresh()).andExpect(status().isTooManyRequests()).andReturn().getResponse();
        assertTrue(Integer.parseInt(full.getHeader("Retry-After")) > 80_000);
        assertEquals(2, repository.of(p.id()).size());
        posted(post(person().browser(), "TREE", fresh()));   // the limit is for one person
    }

    @Test void a_person_who_posts_ten_at_once_makes_one() throws Exception {
        Person p = person();
        List<Visitor> tabs = new ArrayList<>();
        for (int i = 0; i < 10; i++) tabs.add(copy(p.browser()));
        AtomicInteger next = new AtomicInteger();
        List<Integer> answers = together(10, () -> post(tabs.get(next.getAndIncrement()), "ROAD", fresh()).andReturn().getResponse().getStatus());
        assertEquals(1, answers.stream().filter(a -> a == 201).count(), answers.toString());
        assertEquals(9, answers.stream().filter(a -> a == 429).count(), answers.toString());
        assertEquals(1, repository.of(p.id()).size());
    }

    @Test void trying_again_and_again_is_stopped() throws Exception {
        Person p = person();
        Spot pin = fresh();
        for (int i = 0; i < ReportService.TRIES_AN_HOUR; i++) post(p.browser(), "FLOOD", pin, north(pin, 5000)).andExpect(status().isForbidden());
        post(p.browser(), "FLOOD", pin, north(pin, 5000)).andExpect(status().isTooManyRequests());
        post(p.browser(), "FLOOD", pin).andExpect(status().isTooManyRequests());
    }

    // ---- deleting my own ----

    @Test void my_own_post_can_be_deleted_until_someone_confirms_it() throws Exception {
        Person p = person();
        long id = posted(post(p.browser(), "FLOOD", fresh()));
        p.browser().send(delete(MINE + "/" + id)).andExpect(status().isNoContent());
        assertEquals(0, rows(id));
        assertNull(seen(id));
        p.browser().send(delete(MINE + "/" + id)).andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_REPORT"));

        pauseIsOver(p);
        long kept = posted(post(p.browser(), "FLOOD", fresh()));
        confirmed(kept);
        p.browser().send(delete(MINE + "/" + kept)).andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("REPORT_STAYS"));
        assertEquals(2, rows(kept));
    }

    @Test void nobody_else_can_delete_my_post_or_post_as_me() throws Exception {
        Person p = person(), other = person();
        long id = posted(post(p.browser(), "FLOOD", fresh()));
        other.browser().send(delete(MINE + "/" + id)).andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_REPORT"));
        assertEquals(ReportRepository.Withdrawn.NONE, transaction.execute(t -> repository.withdraw(other.id(), id)));
        assertEquals(2, rows(id));
        Spot pin = fresh();
        long theirs = posted(other.browser().send(MockMvcRequestBuilders.post(MINE + "?userId=" + p.id()),
            "type", "TREE", "latitude", pin.latitude(), "longitude", pin.longitude(), "myLatitude", pin.latitude(), "myLongitude", pin.longitude(),
            "userId", p.id(), "user", p.id(), "id", id, "confirmations", 99, "state", "CONFIRMED", "areas", List.of("LK-9999"), "endsAt", "2099-01-01T00:00:00Z"));
        assertEquals(List.of(id), repository.of(p.id()));
        assertEquals(List.of(theirs), repository.of(other.id()));
        assertEquals("NEW", seen(theirs).get("state").asString());
        assertEquals(0, seen(theirs).get("confirmations").asInt());
        assertTrue(Instant.parse(seen(theirs).get("endsAt").asString()).isBefore(Instant.now().plus(Duration.ofHours(7))));
    }

    @Test void posting_needs_a_sign_in_and_our_own_token() throws Exception {
        Spot pin = fresh();
        post(new Visitor(mvc), "FLOOD", pin).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.reason").value("SIGNED_OUT"));
        Person p = person();
        p.browser().cookies.remove("XSRF-TOKEN");
        post(p.browser(), "FLOOD", pin).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("BAD_TOKEN"));
        assertEquals(List.of(), repository.of(p.id()));
    }

    // ---- input ----

    @Test void broken_requests_get_a_short_4xx(CapturedOutput log) throws Exception {
        Person p = person();
        Spot pin = fresh();
        String rest = "\"latitude\":" + pin.latitude() + ",\"longitude\":" + pin.longitude() + ",\"myLatitude\":" + pin.latitude() + ",\"myLongitude\":" + pin.longitude();
        String many = "1,".repeat(100) + "1";
        for (String body : List.of("", "{", "null", "[]", "{" + rest + "}", "{\"type\":null," + rest + "}", "{\"type\":\"flood\"," + rest + "}",
            "{\"type\":\"EARTHQUAKE\"," + rest + "}", "{\"type\":\"' OR 1=1 --\"," + rest + "}", "{\"type\":\"FLOOD\",\"latitude\":7.5,\"longitude\":80.5}",
            "{\"type\":\"FLOOD\"," + rest + ",\"different\":\"x\"}", "{\"type\":\"FLOOD\"," + rest + ",\"different\":[null]}",
            "{\"type\":\"FLOOD\"," + rest + ",\"different\":[\"1' OR '1'='1\"]}", "{\"type\":\"FLOOD\"," + rest + ",\"different\":[" + many + "]}")) {
            var answer = p.browser().send(MockMvcRequestBuilders.post(MINE).contentType("application/json").content(body))
                .andExpect(status().isBadRequest()).andReturn().getResponse();
            assertTrue(answer.getContentAsString().length() < 300 && !answer.getContentAsString().contains("Exception"), answer.getContentAsString());
        }
        for (Spot outside : List.of(new Spot(9.2876, 79.3129), new Spot(0, 0), new Spot(79.84, 6.93), new Spot(1e300, 1e300)))
            post(p.browser(), "FLOOD", outside).andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("OUTSIDE"));
        for (String wrong : List.of("x", "1 OR 1=1", "1'--", "99999999999999999999", "1.5"))
            p.browser().send(delete(MINE + "/{id}", wrong)).andExpect(status().isBadRequest());
        for (long none : List.of(-1L, Long.MAX_VALUE)) p.browser().send(delete(MINE + "/" + none)).andExpect(status().isNotFound());
        assertEquals(List.of(), repository.of(p.id()));
        long[] most = new long[100];
        Arrays.fill(most, Long.MAX_VALUE);
        posted(post(p.browser(), "FLOOD", pin, pin, most));
        assertFalse(log.getAll().contains("Request failed") || log.getAll().contains("ORA-"), "Something was treated as our own fault");
    }

    // ---- the account and the database ----

    @Test void when_the_account_goes_confirmed_posts_stay_without_the_person() throws Exception {
        Person p = person();
        long gone = posted(post(p.browser(), "FLOOD", fresh()));
        pauseIsOver(p);
        long kept = posted(post(p.browser(), "TREE", fresh()));
        confirmed(kept);
        assertNotNull(seen(gone));
        p.browser().send(MockMvcRequestBuilders.post("/api/v1/me/delete"), "password", PASSWORD).andExpect(status().isNoContent());
        assertNull(seen(gone), "Everyone still sees it");
        assertNotNull(seen(kept));
        assertEquals(0, rows(gone));
        assertEquals(2, rows(kept));
        assertNull(jdbc.sql("SELECT user_id FROM report WHERE id = ?").param(kept).query().singleRow().get("USER_ID"));
        // A request that was already past the sign-in check when the account went.
        Spot pin = fresh();
        assertEquals(401, assertThrows(Refused.class, () -> service.post(p.id(), Report.Type.FLOOD, pin, pin, List.of())).getStatusCode().value());
    }

    /** The post is saved but not yet committed when the deletion starts, so the deletion has to wait for it. */
    @Test void a_post_made_while_the_account_goes_does_not_stay_behind() throws Exception {
        Person p = person();
        Spot pin = fresh();
        CompletableFuture<Integer> deletion = new CompletableFuture<>();
        Long id = transaction.execute(t -> {
            Long made = repository.post(p.id(), Report.Type.FLOOD, BigDecimal.valueOf(pin.latitude()), BigDecimal.valueOf(pin.longitude()),
                areas.at(pin.latitude(), pin.longitude()), List.of()).id();
            CompletableFuture.runAsync(() -> {
                try {
                    deletion.complete(p.browser().send(MockMvcRequestBuilders.post("/api/v1/me/delete"),
                        "password", PASSWORD).andReturn().getResponse().getStatus());
                } catch (Exception e) {
                    deletion.completeExceptionally(e);
                }
            });
            assertThrows(TimeoutException.class, () -> deletion.get(2, TimeUnit.SECONDS), "It did not wait");
            return made;
        });
        assertEquals(204, deletion.get(20, TimeUnit.SECONDS));
        assertEquals(0, rows(id));
    }

    @Test void a_post_is_never_saved_without_all_its_areas_and_does_not_count() throws Exception {
        Person p = person();
        int before = jdbc.sql("SELECT COUNT(*) FROM report").query(Integer.class).single();
        assertThrows(DataAccessException.class, () -> transaction.execute(t -> repository.post(p.id(), Report.Type.FLOOD, new BigDecimal("7.1"),
            new BigDecimal("80.1"), List.of("LK-1103", "LK-9999"), List.of())));
        assertEquals(before, jdbc.sql("SELECT COUNT(*) FROM report").query(Integer.class).single());
        posted(post(p.browser(), "FLOOD", fresh()));
    }

    @Test void the_api_cannot_change_a_report_except_through_the_rules() throws Exception {
        long id = posted(post(person().browser(), "FLOOD", fresh()));
        String before = String.valueOf(jdbc.sql("SELECT * FROM report WHERE id = ?").param(id).query().singleRow());
        for (String sql : List.of("UPDATE report SET confirmations = 9", "DELETE FROM report", "INSERT INTO report (type_code, latitude, longitude, ends_at) "
            + "VALUES ('FLOOD', 7, 80, SYSTIMESTAMP + 1)", "UPDATE report_area SET division_code = 'LK-1103'", "DELETE FROM report_area",
            "UPDATE report_type SET hours = 99", "DROP TABLE report", "DROP PACKAGE report_rules")) {
            var e = assertThrows(DataAccessException.class, () -> jdbc.sql(sql).update(), sql);
            String why = String.valueOf(e.getMostSpecificCause().getMessage());
            assertTrue(why.contains("ORA-01031") || why.contains("ORA-41900") || why.contains("ORA-00942") || why.contains("ORA-04043"), sql + ": " + why);
        }
        assertEquals(before, String.valueOf(jdbc.sql("SELECT * FROM report WHERE id = ?").param(id).query().singleRow()));
        for (String sql : List.of("UPDATE report SET ends_at = posted_at", "UPDATE report SET confirmations = -1", "UPDATE report SET type_code = 'OTHER'",
            "INSERT INTO report_area (report_id, division_code) VALUES (-1, 'LK-1103')"))
            assertThrows(DataAccessException.class, () -> owner().sql(sql).update(), sql);
    }

    /** A package with a mistake in it can be saved, and then fails only when it is used. */
    @Test void everything_in_the_database_compiled() {
        assertEquals(List.of(), owner().sql("SELECT object_type || ' ' || object_name FROM user_objects WHERE status <> 'VALID'").query(String.class).list());
        assertEquals(2, owner().sql("SELECT COUNT(*) FROM user_objects WHERE object_name = 'REPORT_RULES'").query(Integer.class).single());
    }

    /** Otherwise one reading of the reports that hangs halfway would keep everyone on an old list until a restart. */
    @Test void a_query_that_hangs_is_given_up() {
        long start = System.nanoTime();
        assertThrows(DataAccessException.class, () -> jdbc.sql("BEGIN DBMS_SESSION.SLEEP(20); END;").update());
        assertTrue(Duration.ofNanos(System.nanoTime() - start).toSeconds() < 13, "Before nginx gives up");
    }

    @Test void both_ways_to_measure_agree() {
        for (double[] s : new double[][] {{6.9344, 79.8428, 6.9524, 79.8428}, {6.0, 80.5, 6.0, 80.518}, {9.8, 80.1, 9.81, 80.11}}) {
            double inDatabase = owner().sql("SELECT report_rules.metres(?, ?, ?, ?) FROM dual").params(s[0], s[1], s[2], s[3]).query(Double.class).single();
            assertEquals(inDatabase, ReportService.metres(new Spot(s[0], s[1]), new Spot(s[2], s[3])), 0.01);
        }
        assertEquals(2001.5, ReportService.metres(new Spot(6.9344, 79.8428), new Spot(6.9524, 79.8428)), 0.1);
        assertEquals(1990.5, ReportService.metres(new Spot(6.0, 80.5), new Spot(6.0, 80.518)), 0.1);
    }

    @Test void the_list_says_when_it_was_read() throws Exception {
        mvc.perform(get(ALL)).andExpect(status().isOk()).andExpect(jsonPath("$.live").value(true)).andExpect(jsonPath("$.asOf").isString());
        new Visitor(mvc).send(delete(ALL)).andExpect(status().isMethodNotAllowed());
        person().browser().send(get(MINE)).andExpect(jsonPath("$", hasSize(0)));
    }
}
