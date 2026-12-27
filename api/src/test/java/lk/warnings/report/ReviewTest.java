package lk.warnings.report;

import lk.warnings.Visitor;
import lk.warnings.admin.AdminLog;
import lk.warnings.report.Report.HiddenReason;
import lk.warnings.report.ReportService.Spot;
import lk.warnings.report.ReviewRepository.Hidden;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;

import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static lk.warnings.Visitor.PASSWORD;
import static lk.warnings.Visitor.together;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Flags, hiding, strikes, the block and the mail to the admin. */
@ExtendWith(OutputCaptureExtension.class)
class ReviewTest extends ReportSteps {
    private static final String FLAGS = "/api/v1/me/flags", STRIKES = "/api/v1/me/strikes", REVIEW = "/api/v1/admin/reports", BLOCKED = "/api/v1/admin/blocked";

    @Autowired ReviewRepository reviews;
    @Autowired ReviewService review;
    @Autowired AdminNews news;
    @Autowired AdminLog adminLog;
    @Autowired JavaMailSenderImpl mailServer;

    private Visitor admin() throws Exception {
        Visitor v = new Visitor(mvc);
        v.send(MockMvcRequestBuilders.post("/api/v1/session"), "email", ADMIN_EMAIL, "password", ADMIN_PASSWORD).andExpect(status().isOk());
        return v;
    }

    private long adminId() {
        return jdbc.sql("SELECT id FROM app_user WHERE email = ?").param(ADMIN_EMAIL).query(Long.class).single();
    }

    private long flood(Person by) throws Exception {
        pauseIsOver(by);
        limits.clear("report-day", String.valueOf(by.id()));
        return posted(post(by.browser(), "FLOOD", fresh()));
    }

    private static ResultActions flag(Person p, long id) throws Exception {
        return p.browser().send(put(FLAGS + "/" + id));
    }

    private static ResultActions hide(Visitor admin, long id, String reason) throws Exception {
        return admin.send(put(REVIEW + "/" + id + "/hidden"), "reason", reason);
    }

    /** Hidden as fake, but it was only a mistake. */
    private static ResultActions correct(Visitor admin, long id) throws Exception {
        return admin.send(delete(REVIEW + "/" + id + "/strike"));
    }

    private void strikes(Person p, int count) throws Exception {
        for (int i = 0; i < count; i++) assertEquals(Hidden.HIDDEN, hideDirectly(flood(p), HiddenReason.FAKE));
    }

    private Hidden hideDirectly(long id, HiddenReason reason) {
        return transaction.execute(t -> reviews.hide(id, reason));
    }

    private int strikesOf(Person p) {
        return jdbc.sql("SELECT COUNT(*) FROM strike WHERE user_id = ?").param(p.id()).query(Integer.class).single();
    }

    /** The lines of the admin's log about this number, oldest first. */
    private List<String> logged(long about) {
        return jdbc.sql("SELECT action FROM admin_log WHERE about = ? ORDER BY id").param(about).query(String.class).list();
    }

    private JsonNode reviewed(boolean hidden, long id) throws Exception {
        for (JsonNode r : json(admin().send(get(REVIEW + "?hidden=" + hidden + "&before=" + (id + 1))).andExpect(status().isOk())).get("reports"))
            if (r.get("id").asLong() == id) return r;
        return null;
    }

    private void disputed(long id) throws Exception {
        for (int i = 0; i < 3; i++) vote(voter(), id, "NOT_TRUE").andExpect(status().isOk());
    }

    /** Starts {@code work} while {@code first} is done but not yet saved, checks that it waits, and gives its answer. */
    private <T> T whileWaiting(Runnable first, Callable<T> work) throws Exception {
        CompletableFuture<T> answer = new CompletableFuture<>();
        transaction.executeWithoutResult(t -> {
            first.run();
            CompletableFuture.runAsync(() -> {
                try {
                    answer.complete(work.call());
                } catch (Exception e) {
                    answer.completeExceptionally(e);
                }
            });
            assertThrows(TimeoutException.class, () -> answer.get(2, TimeUnit.SECONDS), "It did not wait");
        });
        return answer.get(20, TimeUnit.SECONDS);
    }

    // ---- flags ----

    @Test void a_flag_reaches_the_admin_and_nobody_else() throws Exception {
        Person poster = person(), flagger = person();
        long id = flood(poster), other = flood(person());
        String before = seen(id).toString();
        for (int i = 0; i < 2; i++) flag(flagger, id).andExpect(status().isNoContent());   // the second changes nothing
        flag(person(), id).andExpect(status().isNoContent());
        assertEquals(before, seen(id).toString(), "The public can see that it was flagged");
        flagger.browser().send(get(FLAGS)).andExpect(content().json("[" + id + "]"));
        poster.browser().send(get(FLAGS)).andExpect(content().json("[]"));
        JsonNode r = reviewed(false, id);
        assertEquals(2, r.get("flags").asInt());
        assertEquals(poster.id(), r.get("account").asLong());
        assertFalse(r.get("flaggedAt").isNull());
        assertFalse(r.toString().contains("@"));
        assertNull(reviewed(false, other));
        assertNull(reviewed(true, id));
    }

    @Test void who_may_flag_what() throws Exception {
        Person p = person();
        long mine = flood(p), ended = flood(person());
        flag(p, mine).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("OWN_REPORT"));
        ended(ended, 1);
        for (long none : List.of(ended, -1L, Long.MAX_VALUE)) flag(p, none).andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_REPORT"));
        for (String wrong : List.of("x", "1 OR 1=1", "99999999999999999999")) p.browser().send(put(FLAGS + "/{id}", wrong)).andExpect(status().isBadRequest());
        Person stranger = person();
        stranger.browser().cookies.remove("XSRF-TOKEN");
        flag(stranger, mine).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("BAD_TOKEN"));
        assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM report_flag WHERE report_id IN (?, ?)").params(mine, ended).query(Integer.class).single());
        assertTrue(jdbc.sql("SELECT flagged_at FROM report WHERE id = ?").param(mine).query().singleRow().get("FLAGGED_AT") == null);
    }

    @Test void twenty_flags_a_day() throws Exception {
        Person p = person();
        long id = flood(person());
        for (int i = 0; i < 20; i++) flag(p, id).andExpect(status().isNoContent());
        flag(p, id).andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
    }

    @Test void one_person_flagging_ten_times_at_once_counts_once() throws Exception {
        Person p = person();
        long id = flood(person());
        List<Person> tabs = new ArrayList<>();
        for (int i = 0; i < 10; i++) tabs.add(new Person(copy(p.browser()), p.id()));
        AtomicInteger next = new AtomicInteger();
        assertTrue(together(10, () -> flag(tabs.get(next.getAndIncrement()), id).andReturn().getResponse().getStatus()).stream().allMatch(a -> a == 204));
        assertEquals(1, reviewed(false, id).get("flags").asInt());
    }

    // ---- hiding ----

    @Test void a_hidden_report_is_gone_for_everyone_but_the_admin() throws Exception {
        Person poster = person(), other = voter();
        Spot pin = fresh();
        long id = posted(post(poster.browser(), "FLOOD", pin));
        vote(other, id, "SEEN").andExpect(status().isOk());
        flag(other, id).andExpect(status().isNoContent());
        Visitor admin = admin();
        for (int i = 0; i < 2; i++) hide(admin, id, "FAKE").andExpect(status().isNoContent());   // a second click
        assertNull(seen(id));
        for (var mine : List.of(List.of(poster, MINE), List.of(other, VOTES), List.of(other, FLAGS)))
            ((Person) mine.get(0)).browser().send(get((String) mine.get(1))).andExpect(content().json("[]"));
        vote(voter(), id, "SEEN", pin).andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_REPORT"));
        flag(person(), id).andExpect(status().isNotFound());
        poster.browser().send(delete(MINE + "/" + id)).andExpect(status().isNotFound());
        assertEquals("FAKE", reviewed(true, id).get("hiddenReason").asString());
        assertNull(reviewed(false, id));
        assertEquals(1, strikesOf(poster));
        assertEquals(List.of("HIDDEN_FAKE"), logged(id));
        hide(admin, id, "MISTAKE").andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("REPORT_HIDDEN"));
        assertEquals(List.of("HIDDEN_FAKE"), logged(id));
        posted(post(person().browser(), "FLOOD", pin));   // it is not in the way of a real one
        String page = json(admin.send(get("/api/v1/admin/log"))).toString();
        assertTrue(page.contains("\"action\":\"HIDDEN_FAKE\",\"about\":" + id + ","), page);
    }

    @Test void a_mistake_gives_no_strike_and_any_report_can_be_hidden() throws Exception {
        Person p = person();
        long id = flood(p);
        hide(admin(), id, "MISTAKE").andExpect(status().isNoContent());
        assertNull(seen(id));
        assertEquals(0, strikesOf(p));
        assertEquals(List.of("HIDDEN_MISTAKE"), logged(id));
        long late = flood(p);
        ended(late, 20);
        hide(admin(), late, "FAKE").andExpect(status().isNoContent());   // it ended before the admin came
        assertEquals(1, strikesOf(p));
    }

    @Test void broken_requests_to_the_admins_addresses_get_a_short_4xx(CapturedOutput log) throws Exception {
        long id = flood(person());
        Visitor admin = admin();
        for (String body : List.of("", "{", "null", "{}", "{\"reason\":null}", "{\"reason\":\"fake\"}", "{\"reason\":\"' OR 1=1 --\"}"))
            admin.send(put(REVIEW + "/" + id + "/hidden").contentType("application/json").content(body)).andExpect(status().isBadRequest());
        for (String wrong : List.of("x", "1 OR 1=1")) {
            admin.send(put(REVIEW + "/{id}/hidden", wrong), "reason", "FAKE").andExpect(status().isBadRequest());
            admin.send(delete(REVIEW + "/{id}/strike", wrong)).andExpect(status().isBadRequest());
            admin.send(delete(BLOCKED + "/{id}", wrong)).andExpect(status().isBadRequest());
            admin.send(get(REVIEW).param("before", wrong)).andExpect(status().isBadRequest());
            admin.send(get(REVIEW).param("hidden", wrong)).andExpect(status().isBadRequest());
        }
        for (long none : List.of(-1L, Long.MAX_VALUE)) {
            hide(admin, none, "FAKE").andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_REPORT"));
            correct(admin, none).andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_REPORT"));
            admin.send(delete(BLOCKED + "/" + none)).andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NOT_BLOCKED"));
        }
        assertNotNull(seen(id));
        assertFalse(log.getAll().contains("Request failed") || log.getAll().contains("ORA-"), "Something was treated as our own fault");
    }

    @Test void a_long_list_comes_in_pages() throws Exception {
        long first = flood(person());
        owner().sql("""
            INSERT INTO report (type_code, latitude, longitude, posted_at, ends_at, flagged_at)
            SELECT 'TREE', 7, 80, SYSTIMESTAMP - 2, SYSTIMESTAMP - 1, SYSTIMESTAMP FROM dual CONNECT BY LEVEL <= 60""").update();
        owner().sql("INSERT INTO report_area (report_id, division_code) SELECT id, 'LK-1103' FROM report WHERE id > ? AND type_code = 'TREE' AND latitude = 7").param(first).update();
        try {
            JsonNode page = json(admin().send(get(REVIEW)));
            assertEquals(50, page.get("reports").size());
            assertTrue(page.get("more").asBoolean());
            JsonNode next = json(admin().send(get(REVIEW + "?before=" + page.get("reports").get(49).get("id").asLong())));
            assertTrue(next.get("reports").size() >= 10 && next.get("reports").get(0).get("id").asLong() < page.get("reports").get(49).get("id").asLong());
        } finally {
            owner().sql("DELETE FROM report WHERE id > ? AND type_code = 'TREE' AND latitude = 7").param(first).update();
        }
    }

    @Test void hiding_is_never_saved_without_its_line_in_the_log() throws Exception {
        Person p = person();
        long id = flood(p);
        AdminLog broken = mock(AdminLog.class);
        doThrow(new DataAccessResourceFailureException("made up")).when(broken).add(anyLong(), any(), anyLong());
        ReflectionTestUtils.setField(review, "log", broken);
        try {
            hide(admin(), id, "FAKE").andExpect(status().isServiceUnavailable());
        } finally {
            ReflectionTestUtils.setField(review, "log", adminLog);
        }
        assertNotNull(seen(id));
        assertEquals(0, strikesOf(p));
    }

    // ---- strikes and the block ----

    @Test void three_strikes_stop_posting_and_voting_until_the_admin_unblocks() throws Exception {
        Person p = voter();
        long others = flood(person());
        strikes(p, 2);
        p.browser().send(get(STRIKES)).andExpect(jsonPath("$.blocked").value(false)).andExpect(jsonPath("$.strikes.length()").value(2));
        long last = flood(p);
        vote(p, others, "SEEN").andExpect(status().isOk());
        assertFalse(json(admin().send(get(BLOCKED))).toString().contains("\"account\":" + p.id() + ","));
        hide(admin(), last, "FAKE").andExpect(status().isNoContent());

        pauseIsOver(p);
        limits.clear("report-day", String.valueOf(p.id()));
        post(p.browser(), "FLOOD", fresh()).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("BLOCKED"));
        for (String vote : List.of("NOT_TRUE", "SEEN")) vote(p, others, vote).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("BLOCKED"));
        assertEquals(1, seen(others).get("confirmations").asInt());
        flag(p, others).andExpect(status().isNoContent());
        p.browser().send(get(STRIKES)).andExpect(jsonPath("$.blocked").value(true)).andExpect(jsonPath("$.strikes.length()").value(3))
            .andExpect(jsonPath("$.strikes[0].type").value("FLOOD")).andExpect(jsonPath("$.strikes[0].postedAt").exists()).andExpect(jsonPath("$.strikes[0].givenAt").exists());
        person().browser().send(get(STRIKES)).andExpect(content().json("{\"blocked\":false,\"strikes\":[]}"));
        JsonNode blocked = json(admin().send(get(BLOCKED)));
        assertTrue(blocked.toString().contains("\"account\":" + p.id() + ",\"strikes\":3,"), blocked.toString());
        assertFalse(blocked.toString().contains("@"));

        admin().send(delete(BLOCKED + "/" + p.id())).andExpect(status().isNoContent());
        admin().send(delete(BLOCKED + "/" + p.id())).andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NOT_BLOCKED"));
        assertEquals(List.of("UNBLOCKED"), logged(p.id()).stream().filter("UNBLOCKED"::equals).toList());
        p.browser().send(get(STRIKES)).andExpect(content().json("{\"blocked\":false,\"strikes\":[]}"));
        flood(p);
        vote(p, others, "NOT_TRUE").andExpect(status().isOk());
    }

    @Test void a_report_without_a_person_gives_no_strike() throws Exception {
        Person p = person();
        long id = flood(p);
        confirm(id, 1);
        p.browser().send(MockMvcRequestBuilders.post("/api/v1/me/delete"), "password", PASSWORD).andExpect(status().isNoContent());
        assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM strike WHERE report_id = ?").param(id).query(Integer.class).single());
        hide(admin(), id, "FAKE").andExpect(status().isNoContent());
        assertNull(seen(id));
        assertTrue(reviewed(true, id).get("account").isNull());
    }

    // ---- a fake that was only a mistake ----

    private Object hiddenAt(long id) {
        return jdbc.sql("SELECT TO_CHAR(hidden_at, 'YYYY-MM-DD HH24:MI:SS.FF6') FROM report WHERE id = ?").param(id).query(String.class).single();
    }

    @Test void a_corrected_fake_loses_its_strike_and_stays_hidden() throws Exception {
        Person p = person();
        long id = flood(p), other = flood(p);
        Visitor admin = admin();
        for (long fake : List.of(id, other)) hide(admin, fake, "FAKE").andExpect(status().isNoContent());
        Object before = hiddenAt(id);
        for (int i = 0; i < 2; i++) correct(admin, id).andExpect(status().isNoContent());   // a second click
        assertNull(seen(id));
        assertNull(reviewed(false, id));
        JsonNode r = reviewed(true, id);
        assertEquals("MISTAKE", r.get("hiddenReason").asString());
        assertEquals(1, r.get("strikes").asInt(), "Only the strike of this one goes");
        assertEquals("FAKE", reviewed(true, other).get("hiddenReason").asString());
        assertEquals(before, hiddenAt(id), "How long it is kept counts from here");
        assertEquals(List.of("HIDDEN_FAKE", "FAKE_CORRECTED"), logged(id));
        hide(admin, id, "FAKE").andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("REPORT_HIDDEN"));
        assertEquals(1, strikesOf(p));
    }

    @Test void only_one_hidden_as_fake_can_be_corrected() throws Exception {
        Person p = person();
        long open = flood(p), mistake = flood(p);
        strikes(p, 1);
        Visitor admin = admin();
        correct(admin, open).andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_REPORT"));
        assertNotNull(seen(open));
        hide(admin, mistake, "MISTAKE").andExpect(status().isNoContent());
        correct(admin, mistake).andExpect(status().isNoContent());   // it is what was asked for already
        assertEquals(List.of("HIDDEN_MISTAKE"), logged(mistake));
        assertEquals(List.of(), logged(open));
        assertEquals(1, strikesOf(p));
    }

    @Test void a_correction_unblocks_only_when_fewer_than_three_strikes_are_left() throws Exception {
        Person p = person();
        long first = flood(p), second = flood(p), third = flood(p), fourth = flood(p);
        for (long id : List.of(first, second, third, fourth)) assertEquals(Hidden.HIDDEN, hideDirectly(id, HiddenReason.FAKE));
        Visitor admin = admin();
        correct(admin, second).andExpect(status().isNoContent());
        p.browser().send(get(STRIKES)).andExpect(jsonPath("$.blocked").value(true)).andExpect(jsonPath("$.strikes.length()").value(3));
        assertTrue(json(admin.send(get(BLOCKED))).toString().contains("\"account\":" + p.id() + ",\"strikes\":3,"));
        correct(admin, fourth).andExpect(status().isNoContent());
        p.browser().send(get(STRIKES)).andExpect(jsonPath("$.blocked").value(false)).andExpect(jsonPath("$.strikes.length()").value(2));
        assertFalse(json(admin.send(get(BLOCKED))).toString().contains("\"account\":" + p.id() + ","));
        flood(p);
    }

    @Test void a_correction_after_the_person_was_unblocked_takes_no_other_strike() throws Exception {
        Person p = person();
        long wrong = flood(p);
        assertEquals(Hidden.HIDDEN, hideDirectly(wrong, HiddenReason.FAKE));
        strikes(p, 2);
        Visitor admin = admin();
        admin.send(delete(BLOCKED + "/" + p.id())).andExpect(status().isNoContent());
        strikes(p, 1);
        correct(admin, wrong).andExpect(status().isNoContent());
        assertEquals("MISTAKE", reviewed(true, wrong).get("hiddenReason").asString());
        assertEquals(1, strikesOf(p));
    }

    @Test void a_fake_without_a_person_can_be_corrected_too() throws Exception {
        Person p = person();
        long id = flood(p);
        confirm(id, 1);
        p.browser().send(MockMvcRequestBuilders.post("/api/v1/me/delete"), "password", PASSWORD).andExpect(status().isNoContent());
        Visitor admin = admin();
        hide(admin, id, "FAKE").andExpect(status().isNoContent());
        correct(admin, id).andExpect(status().isNoContent());
        assertEquals("MISTAKE", reviewed(true, id).get("hiddenReason").asString());
        assertEquals(List.of("HIDDEN_FAKE", "FAKE_CORRECTED"), logged(id));
    }

    @Test void a_correction_is_never_saved_without_its_line_in_the_log() throws Exception {
        Person p = person();
        long id = flood(p);
        assertEquals(Hidden.HIDDEN, hideDirectly(id, HiddenReason.FAKE));
        AdminLog broken = mock(AdminLog.class);
        doThrow(new DataAccessResourceFailureException("made up")).when(broken).add(anyLong(), any(), anyLong());
        ReflectionTestUtils.setField(review, "log", broken);
        try {
            correct(admin(), id).andExpect(status().isServiceUnavailable());
        } finally {
            ReflectionTestUtils.setField(review, "log", adminLog);
        }
        assertEquals("FAKE", reviewed(true, id).get("hiddenReason").asString());
        assertEquals(1, strikesOf(p));
    }

    @Test void the_admin_can_report_a_warning_that_nobody_reported() throws Exception {
        long id = flood(person());
        assertNull(reviewed(false, id));
        admin().send(put(FLAGS + "/" + id)).andExpect(status().isNoContent());
        assertEquals(1, reviewed(false, id).get("flags").asInt());
    }

    // ---- deleting a flagged post ----

    @Test void deleting_a_flagged_or_disputed_post_takes_it_off_the_map_but_not_from_the_admin() throws Exception {
        for (boolean flagged : List.of(true, false)) {
            Person p = person();
            Spot pin = fresh();
            long id = posted(post(p.browser(), "FLOOD", pin));
            if (flagged) flag(person(), id).andExpect(status().isNoContent());
            else disputed(id);
            p.browser().send(delete(MINE + "/" + id)).andExpect(status().isNoContent());
            assertNull(seen(id));
            p.browser().send(get(MINE)).andExpect(content().json("[]"));
            p.browser().send(delete(MINE + "/" + id)).andExpect(status().isNotFound());
            posted(post(person().browser(), "FLOOD", pin));
            assertNotNull(reviewed(false, id));
            hide(admin(), id, "FAKE").andExpect(status().isNoContent());
            assertEquals(1, strikesOf(p));
        }
        Person honest = person();
        long id = flood(honest);
        honest.browser().send(delete(MINE + "/" + id)).andExpect(status().isNoContent());
        assertEquals(0, rows(id), "Nobody flagged it, so nothing stays");
    }

    // ---- how long things are kept ----

    @Test void flagged_ones_stay_7_days_hidden_ones_30_and_strikes_for_good() throws Exception {
        Person p = person();
        long flagged = flood(p), hidden = flood(p);
        flag(person(), flagged).andExpect(status().isNoContent());
        hideDirectly(hidden, HiddenReason.FAKE);
        kept(flagged, hidden, 6, 29);
        assertTrue(rows(flagged) > 0 && rows(hidden) > 0);
        kept(flagged, hidden, 8, 31);
        assertEquals(0, rows(flagged) + rows(hidden));
        assertEquals(1, strikesOf(p));
        p.browser().send(get(STRIKES)).andExpect(jsonPath("$.strikes[0].type").value("FLOOD"));
    }

    private void kept(long flagged, long hidden, int days, int hiddenDays) {
        owner().sql("UPDATE report SET posted_at = SYSTIMESTAMP - 40, ends_at = SYSTIMESTAMP - NUMTODSINTERVAL(?, 'DAY') WHERE id = ?").params(days, flagged).update();
        owner().sql("UPDATE report SET posted_at = SYSTIMESTAMP - 40, ends_at = SYSTIMESTAMP - 35, hidden_at = SYSTIMESTAMP - NUMTODSINTERVAL(?, 'DAY') WHERE id = ?")
            .params(hiddenDays, hidden).update();
        service.removeOld();
    }

    // ---- at the same moment ----

    @Test void hiding_one_report_eight_times_at_once_gives_one_strike_and_one_line() throws Exception {
        Person p = person();
        long id = flood(p);
        List<Visitor> tabs = new ArrayList<>();
        Visitor admin = admin();
        for (int i = 0; i < 8; i++) tabs.add(copy(admin));
        AtomicInteger next = new AtomicInteger();
        assertTrue(together(8, () -> hide(tabs.get(next.getAndIncrement()), id, "FAKE").andReturn().getResponse().getStatus()).stream().allMatch(a -> a == 204));
        assertEquals(1, strikesOf(p));
        assertEquals(1, logged(id).size());
    }

    @Test void correcting_one_report_eight_times_at_once_gives_one_line() throws Exception {
        Person p = person();
        strikes(p, 1);
        long id = flood(p);
        assertEquals(Hidden.HIDDEN, hideDirectly(id, HiddenReason.FAKE));
        List<Visitor> tabs = new ArrayList<>();
        Visitor admin = admin();
        for (int i = 0; i < 8; i++) tabs.add(copy(admin));
        AtomicInteger next = new AtomicInteger();
        assertTrue(together(8, () -> correct(tabs.get(next.getAndIncrement()), id).andReturn().getResponse().getStatus()).stream().allMatch(a -> a == 204));
        assertEquals(1, strikesOf(p));
        assertEquals(List.of("FAKE_CORRECTED"), logged(id));
    }

    /** It waits for the person, so it counts the strikes that are left. */
    @Test void a_post_that_waits_for_the_correction_is_accepted() throws Exception {
        Person p = person();
        long wrong = flood(p);
        assertEquals(Hidden.HIDDEN, hideDirectly(wrong, HiddenReason.FAKE));
        strikes(p, 2);
        pauseIsOver(p);
        limits.clear("report-day", String.valueOf(p.id()));
        Spot pin = fresh();
        assertEquals(201, whileWaiting(() -> assertEquals(ReviewRepository.Corrected.CORRECTED, reviews.correct(wrong)),
            () -> post(p.browser(), "TREE", pin).andReturn().getResponse().getStatus()));
    }

    @Test void correcting_while_the_account_goes_works_for_both() throws Exception {
        Visitor admin = admin();
        for (int i = 0; i < 8; i++) {
            Person p = person();
            long id = flood(p);
            confirm(id, 1);
            assertEquals(Hidden.HIDDEN, hideDirectly(id, HiddenReason.FAKE));
            AtomicInteger next = new AtomicInteger();
            assertEquals(List.of(204, 204), together(2, () -> (next.getAndIncrement() == 0 ? correct(admin, id)
                : p.browser().send(MockMvcRequestBuilders.post("/api/v1/me/delete"), "password", PASSWORD)).andReturn().getResponse().getStatus()));
            assertEquals("MISTAKE", reviewed(true, id).get("hiddenReason").asString());
            assertEquals(0, strikesOf(p));
        }
    }

    @Test void a_post_and_a_vote_that_wait_for_the_third_strike_are_refused() throws Exception {
        for (boolean posting : List.of(true, false)) {
            Person p = voter();
            long others = flood(person());
            strikes(p, 2);
            long last = flood(p);
            pauseIsOver(p);
            limits.clear("report-day", String.valueOf(p.id()));
            Spot pin = fresh();
            assertEquals(403, whileWaiting(() -> assertEquals(Hidden.HIDDEN, reviews.hide(last, HiddenReason.FAKE)),
                () -> (posting ? post(p.browser(), "TREE", pin) : vote(p, others, "SEEN")).andReturn().getResponse().getStatus()));
        }
    }

    /** They wait for the report itself, and must then not bring it back. */
    @Test void a_vote_or_flag_that_waits_for_the_hiding_does_not_bring_it_back() throws Exception {
        for (boolean voting : List.of(true, false)) {
            Person other = voter();
            long id = flood(person());
            Spot pin = repository.spot(id).orElseThrow();
            assertEquals(404, whileWaiting(() -> assertEquals(Hidden.HIDDEN, reviews.hide(id, HiddenReason.MISTAKE)),
                () -> (voting ? vote(other, id, "SEEN", pin) : flag(other, id)).andReturn().getResponse().getStatus()));
            assertTrue(repository.active().stream().noneMatch(r -> r.id() == id));
            assertEquals(0, jdbc.sql("SELECT confirmations FROM report WHERE id = ?").param(id).query(Integer.class).single());
        }
    }

    /** They were waiting already when it was hidden, so the time they looked for active reports is before its new end. */
    @Test void who_was_waiting_before_it_was_hidden_does_not_bring_it_back() throws Exception {
        for (int i = 0; i < 3; i++) {
            Person poster = person(), other = voter();
            long id = flood(poster);
            Spot pin = repository.spot(id).orElseThrow();
            Callable<ResultActions> late = List.<Callable<ResultActions>>of(() -> vote(other, id, "SEEN", pin), () -> flag(other, id),
                () -> poster.browser().send(delete(MINE + "/" + id))).get(i);
            try (Connection hiding = ownerDatabase().getConnection(); Statement sql = hiding.createStatement()) {
                hiding.setAutoCommit(false);
                sql.execute("SELECT id FROM report WHERE id = " + id + " FOR UPDATE");
                var answer = CompletableFuture.supplyAsync(() -> {
                    try {
                        return late.call().andReturn().getResponse().getStatus();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
                assertThrows(TimeoutException.class, () -> answer.get(2, TimeUnit.SECONDS), "It did not wait");
                sql.execute("UPDATE report SET hidden_at = SYSTIMESTAMP, hidden_reason = 'FAKE', ends_at = SYSTIMESTAMP WHERE id = " + id);
                hiding.commit();
                assertEquals(404, answer.get(20, TimeUnit.SECONDS), "Number " + i);
            }
            assertTrue(repository.active().stream().noneMatch(r -> r.id() == id));
            assertTrue(rows(id) > 0);
        }
    }

    @Test void a_deletion_that_waits_for_the_first_flag_leaves_it_for_the_admin() throws Exception {
        Person p = person(), other = person();
        long id = flood(p);
        assertEquals(204, whileWaiting(() -> repository.flag(other.id(), id),
            () -> p.browser().send(delete(MINE + "/" + id)).andReturn().getResponse().getStatus()));
        assertNull(seen(id));
        assertNotNull(reviewed(false, id));
    }

    /** Hiding locks the person first, like the deletion. The other way round, Oracle could end one of them with an error. */
    @Test void hiding_while_the_account_goes_works_for_both() throws Exception {
        Visitor admin = admin();
        for (int i = 0; i < 8; i++) {
            Person p = person();
            long id = flood(p);
            confirm(id, 1);
            AtomicInteger next = new AtomicInteger();
            assertEquals(List.of(204, 204), together(2, () -> (next.getAndIncrement() == 0 ? hide(admin, id, "FAKE")
                : p.browser().send(MockMvcRequestBuilders.post("/api/v1/me/delete"), "password", PASSWORD)).andReturn().getResponse().getStatus()));
            assertNull(seen(id));
            assertEquals(0, strikesOf(p));
        }
    }

    // ---- the mail to the admin ----

    /** So that only what comes next is new, and the ten minutes are over. */
    private int settled() throws Exception {
        limits.clear("admin-news", "all");
        news.send();
        limits.clear("admin-news", "all");
        return Visitor.mails(MAIL, ADMIN_EMAIL);
    }

    @Test void the_admin_gets_one_mail_for_all_that_is_new_and_none_twice() throws Exception {
        int before = settled();
        long flagged = flood(person()), disputed = flood(person()), both = flood(person()), hidden = flood(person());
        news.send();
        assertEquals(before, Visitor.mails(MAIL, ADMIN_EMAIL), "Nothing has happened");
        Person flagger = person();
        for (long id : List.of(flagged, both, hidden)) flag(flagger, id).andExpect(status().isNoContent());
        for (long id : List.of(disputed, both)) disputed(id);
        hideDirectly(hidden, HiddenReason.MISTAKE);
        assertTrue(together(4, () -> {   // as if there were four copies of the API
            news.send();
            return true;
        }).stream().allMatch(ok -> ok));
        assertEquals(before + 1, Visitor.mails(MAIL, ADMIN_EMAIL));
        String text = Visitor.mail(MAIL, ADMIN_EMAIL, before).get("Text").asString();
        assertTrue(text.contains("Flagged: 2") && text.contains("Disputed: 2"), text);
        assertFalse(text.contains("@") || text.contains("7."), text);

        for (String vote : List.of("SEEN", "SEEN", "SEEN", "NOT_TRUE")) vote(voter(), disputed, vote).andExpect(status().isOk());   // over, and disputed again
        assertEquals("DISPUTED", seen(disputed).get("state").asString());
        flag(person(), flagged).andExpect(status().isNoContent());
        limits.clear("admin-news", "all");
        news.send();
        assertEquals(before + 1, Visitor.mails(MAIL, ADMIN_EMAIL), "Told twice about the same");
    }

    @Test void the_next_mail_waits_ten_minutes_and_nothing_is_lost() throws Exception {
        int before = settled();
        flag(person(), flood(person())).andExpect(status().isNoContent());
        news.send();
        flag(person(), flood(person())).andExpect(status().isNoContent());
        news.send();
        assertEquals(before + 1, Visitor.mails(MAIL, ADMIN_EMAIL));
        owner().sql("UPDATE rate_limit SET ends_at = SYSTIMESTAMP").update();
        news.look();   // as the timer does it
        assertTrue(Visitor.mail(MAIL, ADMIN_EMAIL, before + 1).get("Text").asString().contains("Flagged: 1"));
    }

    @Test void with_mail_down_flags_work_and_the_mail_comes_later(CapturedOutput log) throws Exception {
        int before = settled(), port = mailServer.getPort();
        Person flagger = person();
        long flagged = flood(person()), other = flood(person());
        List<Person> voters = List.of(voter(), voter(), voter());
        mailServer.setPort(1);
        try {
            flag(flagger, flagged).andExpect(status().isNoContent());
            for (Person p : voters) vote(p, other, "NOT_TRUE").andExpect(status().isOk());
            assertThrows(MailException.class, () -> news.send());
        } finally {
            mailServer.setPort(port);
        }
        news.send();
        String text = Visitor.mail(MAIL, ADMIN_EMAIL, before).get("Text").asString();
        assertTrue(text.contains("Flagged: 1") && text.contains("Disputed: 1"), text);
        assertFalse(log.getAll().contains(ADMIN_EMAIL));
    }
}
