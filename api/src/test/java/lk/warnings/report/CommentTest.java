package lk.warnings.report;

import lk.warnings.Visitor;
import lk.warnings.web.Refused;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Writing, reading, reporting and deleting comments. */
@ExtendWith(OutputCaptureExtension.class)
class CommentTest extends ReportSteps {
    private static final String OWN = "/api/v1/me/comments/", FLAGS = "/api/v1/me/comment-flags/", ADMIN = "/api/v1/admin/comments", BLOCKED = "/api/v1/admin/blocked/";

    @Autowired AdminNews news;

    private Visitor admin() throws Exception {
        Visitor v = new Visitor(mvc);
        v.send(MockMvcRequestBuilders.post("/api/v1/session"), "email", ADMIN_EMAIL, "password", ADMIN_PASSWORD).andExpect(status().isOk());
        return v;
    }

    private long flood(Person by) throws Exception {
        pauseIsOver(by);
        return posted(post(by.browser(), "FLOOD", fresh()));
    }

    private static ResultActions say(Person p, long report, String text) throws Exception {
        return p.browser().send(MockMvcRequestBuilders.post(MINE + "/" + report + "/comments"), "text", text);
    }

    private static ResultActions flag(Person p, long comment) throws Exception {
        return p.browser().send(put(FLAGS + comment));
    }

    /** What a guest reads. */
    private JsonNode read(long report) throws Exception {
        return json(mvc.perform(get(ALL + "/" + report + "/comments")).andExpect(status().isOk())).get("comments");
    }

    private JsonNode mine(Person p, long report) throws Exception {
        return json(p.browser().send(get(MINE + "/" + report + "/comments")).andExpect(status().isOk()));
    }

    private JsonNode atAdmin(Visitor admin, long comment) throws Exception {
        for (JsonNode c : json(admin.send(get(ADMIN)).andExpect(status().isOk())).get("comments")) if (c.get("id").asLong() == comment) return c;
        return null;
    }

    private int count(String table, long id) {
        return count(table, "id", id);
    }

    private int count(String table, String column, long id) {
        return owner().sql("SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?").param(id).query(Integer.class).single();
    }

    private void endedDaysAgo(long id, int days) {
        assertEquals(1, owner().sql("UPDATE report SET posted_at = SYSTIMESTAMP - 20, ends_at = SYSTIMESTAMP - ? WHERE id = ?").params(days, id).update());
    }

    // ---- writing and reading ----

    @Test void everyone_reads_the_newest_first_and_never_who_wrote_it() throws Exception {
        Person poster = person(), other = person();
        long id = flood(poster);
        long first = posted(say(other, id, "The water is up to the bridge")), second = posted(say(poster, id, "ගංවතුර වැඩි වෙනවා ශ්‍රී"));
        JsonNode all = read(id);
        assertEquals(2, all.size());
        assertEquals(second, all.get(0).get("id").asLong());
        assertEquals("ගංවතුර වැඩි වෙනවා ශ්‍රී", all.get(0).get("text").asString());
        assertEquals(first, all.get(1).get("id").asLong());
        // The number is missing for who posted the warning.
        assertEquals(List.of("id", "postedAt", "text"), all.get(0).propertyNames().stream().sorted().toList());
        assertEquals(List.of("id", "member", "postedAt", "text"), all.get(1).propertyNames().stream().sorted().toList());

        assertEquals("[%d]".formatted(first), mine(other, id).get("own").toString());
        assertEquals("[%d]".formatted(second), mine(poster, id).get("own").toString());
        // It is not a vote.
        assertEquals(0, seen(id).get("confirmations").asInt());
    }

    /** The numbers under a warning, oldest first. 0: who posted it. */
    private List<Integer> members(long report) throws Exception {
        var all = new ArrayList<Integer>();
        for (JsonNode c : read(report)) all.add(0, c.has("member") ? c.get("member").asInt() : 0);
        return all;
    }

    @Test void a_person_keeps_one_number_on_a_warning_and_has_another_on_the_next() throws Exception {
        Person poster = person(), a = person(), b = person();
        long one = flood(poster), two = flood(person());
        int i = 0;
        for (Person p : List.of(poster, a, b, a, poster, b)) say(p, one, "Comment " + i++).andExpect(status().isCreated());
        assertEquals(List.of(0, 1, 2, 1, 0, 2), members(one));
        for (Person p : List.of(b, poster, a)) say(p, two, "Comment " + i++).andExpect(status().isCreated());
        assertEquals(List.of(1, 2, 3), members(two));
    }

    @Test void people_who_write_at_once_get_different_numbers_and_one_person_only_one() throws Exception {
        long id = flood(person());
        List<Person> people = List.of(person(), person(), person(), person());
        AtomicInteger n = new AtomicInteger();
        Visitor.together(12, () -> {
            int i = n.getAndIncrement();
            Person p = people.get(i % 4);
            return say(new Person(copy(p.browser()), p.id()), id, "Number " + i).andExpect(status().isCreated());
        });
        assertEquals(List.of(1, 1, 1, 2, 2, 2, 3, 3, 3, 4, 4, 4), members(id).stream().sorted().toList());
        for (Person p : people) assertEquals(1, owner().sql("SELECT COUNT(DISTINCT member_no) FROM report_comment WHERE report_id = ? AND user_id = ?")
            .params(id, p.id()).query(Integer.class).single());
    }

    @Test void nobody_gets_the_number_of_a_person_whose_comments_are_gone() throws Exception {
        Person deletes = person(), leaves = person();
        long id = flood(person());
        say(person(), id, "First").andExpect(status().isCreated());
        long gone = posted(say(deletes, id, "Second"));
        deletes.browser().send(delete(OWN + gone)).andExpect(status().isNoContent());
        say(leaves, id, "Third").andExpect(status().isCreated());
        leaves.browser().send(MockMvcRequestBuilders.post("/api/v1/me/delete"), "password", Visitor.PASSWORD).andExpect(status().isNoContent());
        say(person(), id, "Fourth").andExpect(status().isCreated());
        assertEquals(List.of(1, 4), members(id));
        // Nothing is kept about who had which number, so also this person starts again.
        say(deletes, id, "Back").andExpect(status().isCreated());
        assertEquals(List.of(1, 4, 5), members(id));
    }

    @Test void twenty_at_a_time() throws Exception {
        long id = flood(person());
        Person a = person(), b = person(), c = person();
        for (int i = 0; i < 21; i++) say(List.of(a, b, c).get(i / 8), id, "Comment " + i).andExpect(status().isCreated());
        JsonNode page = json(mvc.perform(get(ALL + "/" + id + "/comments")));
        assertEquals(20, page.get("comments").size());
        assertTrue(page.get("more").asBoolean());
        JsonNode rest = json(mvc.perform(get(ALL + "/" + id + "/comments").param("before", page.get("comments").get(19).get("id").asString())));
        assertEquals(1, rest.get("comments").size());
        assertEquals("Comment 0", rest.get("comments").get(0).get("text").asString());
        assertFalse(rest.get("more").asBoolean());
    }

    @Test void only_text_that_can_be_read_is_taken() throws Exception {
        Person p = person();
        long id = flood(person());
        for (String bad : List.of("", "   \n ", "\u200d\u200b", "a".repeat(301), "bell\u0007", "null\u0000", "turned \u202e round"))
            say(p, id, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("BAD_COMMENT"));
        p.browser().send(MockMvcRequestBuilders.post(MINE + "/" + id + "/comments"), "text", null).andExpect(status().isBadRequest());
        assertEquals(0, read(id).size());

        // An emoji is one character for the person and for Oracle, but two for Java.
        String longest = "🌊".repeat(300);
        say(p, id, longest).andExpect(status().isCreated());
        assertEquals(longest, read(id).get(0).get("text").asString());
        say(p, id, "  <script>alert(1)</script>\r\n\r\n\r\n\tthen this ").andExpect(status().isCreated());
        assertEquals("<script>alert(1)</script>\n\nthen this", read(id).get(0).get("text").asString());
    }

    @Test void a_guest_can_read_but_not_write_report_or_delete() throws Exception {
        long id = flood(person()), c = posted(say(person(), id, "Still here"));
        Visitor guest = new Visitor(mvc);
        guest.send(MockMvcRequestBuilders.post(MINE + "/" + id + "/comments"), "text", "Hi").andExpect(status().isUnauthorized());
        guest.send(put(FLAGS + c)).andExpect(status().isUnauthorized());
        guest.send(delete(OWN + c)).andExpect(status().isUnauthorized());
        assertEquals(1, read(id).size());
    }

    @Test void the_same_text_sent_again_is_one_comment_but_later_it_is_a_new_one() throws Exception {
        Person p = person();
        long id = flood(person());
        List<Integer> answers = Visitor.together(8, () -> say(new Person(copy(p.browser()), p.id()), id, "Road is still closed").andReturn().getResponse().getStatus());
        assertEquals(List.of(201), answers.stream().distinct().toList());
        assertEquals(1, read(id).size());
        long first = read(id).get(0).get("id").asLong();
        assertEquals(first, posted(say(p, id, "Road is still closed")));
        owner().sql("UPDATE report_comment SET posted_at = posted_at - INTERVAL '11' MINUTE WHERE id = ?").param(first).update();
        assertNotEquals(first, posted(say(p, id, "Road is still closed")));
        assertEquals(2, read(id).size());
        // Somebody else may say the same.
        say(person(), id, "Road is still closed").andExpect(status().isCreated());
        assertEquals(3, read(id).size());
    }

    @Test void thirty_an_hour_also_when_many_come_at_once() throws Exception {
        Person p = person();
        long id = flood(person());
        for (int i = 0; i < 20; i++) say(p, id, "Before " + i).andExpect(status().isCreated());
        AtomicInteger n = new AtomicInteger();
        List<Integer> answers = Visitor.together(25, () -> say(new Person(copy(p.browser()), p.id()), id, "Number " + n.incrementAndGet()).andReturn().getResponse().getStatus());
        assertEquals(10, answers.stream().filter(s -> s == 201).count(), answers.toString());
        assertEquals(15, answers.stream().filter(s -> s == 429).count(), answers.toString());
        assertEquals(30, count("report_comment", "report_id", id));
        say(p, id, "One more").andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After")).andExpect(jsonPath("$.reason").value("TOO_MANY"));
    }

    @Test void a_warning_that_is_over_takes_no_more() throws Exception {
        Person poster = person(), p = person();
        long id = flood(poster);
        say(p, id, "Before").andExpect(status().isCreated());
        vote(poster, id, "CLEARED").andExpect(status().isOk());
        say(p, id, "After").andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("REPORT_CLEARED"));
        assertEquals(1, read(id).size());   // it can still be read for the hour that it is on the map

        ended(id, 1);
        say(p, id, "After").andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_REPORT"));
        assertEquals(0, read(id).size());
        say(p, 999_999_999, "Nowhere").andExpect(status().isNotFound());
        assertEquals(0, read(999_999_999).size());
    }

    @Test void a_disputed_warning_can_still_be_talked_about() throws Exception {
        long id = flood(person());
        for (int i = 0; i < 3; i++) vote(person(), id, "NOT_TRUE").andExpect(status().isOk());
        assertEquals("DISPUTED", seen(id).get("state").asString());
        say(person(), id, "I am here and there is no water").andExpect(status().isCreated());
    }

    @Test void nobody_reads_the_comments_of_a_hidden_warning() throws Exception {
        long id = flood(person());
        say(person(), id, "Look at this").andExpect(status().isCreated());
        admin().send(put("/api/v1/admin/reports/" + id + "/hidden")).andExpect(status().isNoContent());
        assertEquals(0, read(id).size());
        say(person(), id, "Where is it?").andExpect(status().isNotFound());
    }

    // ---- deleting ----

    @Test void only_the_writer_deletes_a_comment() throws Exception {
        Person poster = person(), p = person();
        long id = flood(poster), c = posted(say(p, id, "Wrong place, sorry"));
        for (Person other : List.of(poster, person()))
            other.browser().send(delete(OWN + c)).andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_COMMENT"));
        assertEquals(1, read(id).size());
        p.browser().send(delete(OWN + c)).andExpect(status().isNoContent());
        assertEquals(0, read(id).size());
        p.browser().send(delete(OWN + c)).andExpect(status().isNotFound());
        assertEquals(0, count("report_comment", c));
    }

    @Test void comments_go_with_the_warning() throws Exception {
        Person poster = person();
        long id = flood(poster), c = posted(say(person(), id, "I see nothing"));
        poster.browser().send(delete(MINE + "/" + id)).andExpect(status().isNoContent());
        assertEquals(0, count("report", id) + count("report_comment", c));
    }

    @Test void a_reported_comment_stays_for_the_admin_when_the_warning_goes() throws Exception {
        Person poster = person();
        long id = flood(poster), c = posted(say(person(), id, "Something rude"));
        flag(poster, c).andExpect(status().isNoContent());
        poster.browser().send(delete(MINE + "/" + id)).andExpect(status().isNoContent());
        assertNull(seen(id));
        assertEquals(0, read(id).size());
        assertNotNull(atAdmin(admin(), c));

        endedDaysAgo(id, 6);
        service.removeOld();
        assertEquals(1, count("report_comment", c));
        endedDaysAgo(id, 8);
        service.removeOld();
        assertEquals(0, count("report", id) + count("report_comment", c));
    }

    // ---- reporting and the admin ----

    @Test void a_comment_is_reported_once_and_not_by_its_writer() throws Exception {
        Person p = person(), writer = person();
        long id = flood(person()), c = posted(say(writer, id, "Something rude"));
        flag(writer, c).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("OWN_COMMENT"));
        assertNull(atAdmin(admin(), c));
        Visitor.together(6, () -> flag(new Person(copy(p.browser()), p.id()), c).andExpect(status().isNoContent()));
        flag(person(), c).andExpect(status().isNoContent());
        assertEquals("[%d]".formatted(c), mine(p, id).get("flagged").toString());
        assertEquals("[]", mine(writer, id).get("flagged").toString());
        JsonNode card = atAdmin(admin(), c);
        assertEquals(2, card.get("flags").asInt());
        assertEquals("Something rude", card.get("text").asString());
        assertEquals("FLOOD", card.get("type").asString());
        assertEquals(id, card.get("report").asLong());
        assertEquals(writer.id(), card.get("account").asLong());
        assertFalse(card.get("blocked").asBoolean());
        assertEquals(jdbc.sql("SELECT COUNT(flagged_at) FROM report_comment").query(Integer.class).single(), json(admin().send(get("/api/v1/admin/reports"))).get("comments").asInt());
        assertEquals(1, read(id).size(), "Everyone can read it until the admin deletes it");
        flag(p, 999_999_999).andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_COMMENT"));
        ended(id, 1);
        flag(person(), c).andExpect(status().isNotFound());
    }

    @Test void reported_comments_and_warnings_share_one_limit() throws Exception {
        Person p = person();
        long id = flood(person()), c = posted(say(person(), id, "Something rude"));
        for (int i = 0; i < 10; i++) {
            flag(p, c).andExpect(status().isNoContent());
            p.browser().send(put("/api/v1/me/flags/" + id)).andExpect(status().isNoContent());
        }
        flag(p, c).andExpect(status().isTooManyRequests());
    }

    @Test void the_admin_deletes_a_comment_and_the_log_has_only_its_number() throws Exception {
        long id = flood(person()), c = posted(say(person(), id, "Something rude"));
        Person user = person();
        user.browser().send(delete(ADMIN + "/" + c)).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("NOT_ADMIN"));
        user.browser().send(get(ADMIN)).andExpect(status().isForbidden());
        assertEquals(1, read(id).size());
        Visitor admin = admin();
        admin.send(delete(ADMIN + "/" + c)).andExpect(status().isNoContent());
        assertEquals(0, read(id).size());
        admin.send(delete(ADMIN + "/" + c)).andExpect(status().isNotFound());
        String log = json(admin.send(get("/api/v1/admin/log"))).toString();
        assertEquals(1, jdbc.sql("SELECT COUNT(*) FROM admin_log WHERE action = 'COMMENT_DELETED' AND about = ?").param(c).query(Integer.class).single());
        assertTrue(log.contains("COMMENT_DELETED") && !log.contains("rude"), log);
    }

    @Test void a_blocked_person_reads_reports_and_deletes_but_does_not_write() throws Exception {
        Person p = person();
        long id = flood(person()), own = posted(say(p, id, "Before the block")), other = posted(say(person(), id, "Something rude"));
        Visitor admin = admin();
        admin.send(put(BLOCKED + p.id())).andExpect(status().isNoContent());
        say(p, id, "After the block").andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("BLOCKED"));
        flag(p, other).andExpect(status().isNoContent());
        p.browser().send(delete(OWN + own)).andExpect(status().isNoContent());
        flag(person(), other).andExpect(status().isNoContent());
        assertEquals(1, read(id).size());
        admin.send(delete(BLOCKED + p.id())).andExpect(status().isNoContent());
        say(p, id, "After the block").andExpect(status().isCreated());
    }

    @Test void a_block_and_comments_at_the_same_moment_leave_none_after_the_block() throws Exception {
        Person p = person();
        long id = flood(person());
        Visitor admin = admin();
        AtomicInteger n = new AtomicInteger();
        Visitor.together(9, () -> {
            int i = n.incrementAndGet();
            return i == 5 ? admin.send(put(BLOCKED + p.id())) : say(new Person(copy(p.browser()), p.id()), id, "Number " + i);
        });
        assertEquals(0, owner().sql("SELECT COUNT(*) FROM report_comment c JOIN app_user u ON u.id = c.user_id WHERE u.id = ? AND c.posted_at > u.blocked_at")
            .param(p.id()).query(Integer.class).single());
        admin.send(delete(BLOCKED + p.id())).andExpect(status().isNoContent());
    }

    @Test void the_mail_counts_them_and_neither_the_mail_nor_the_log_holds_the_text(CapturedOutput log) throws Exception {
        limits.clear("admin-news", "all");
        news.send();
        int before = Visitor.mails(MAIL, ADMIN_EMAIL);
        long id = flood(person()), c = posted(say(person(), id, "Somethingveryrude"));
        limits.clear("admin-news", "all");
        news.send();
        assertEquals(before, Visitor.mails(MAIL, ADMIN_EMAIL), "Nobody reported anything");
        flag(person(), c).andExpect(status().isNoContent());
        news.send();
        String text = Visitor.mail(MAIL, ADMIN_EMAIL, before).get("Text").asString();
        assertTrue(text.contains("Flagged: 0") && text.contains("Reported comments: 1") && !text.contains("rude"), text);
        limits.clear("admin-news", "all");
        news.send();
        assertEquals(before + 1, Visitor.mails(MAIL, ADMIN_EMAIL), "Told twice about the same");
        assertFalse(log.getAll().contains("Somethingveryrude"));
    }

    @Test void people_who_leave_while_others_write_and_report_get_in_nobodys_way() throws Exception {
        Person a = person(), b = person();
        long mineA = flood(a), mineB = flood(b);
        long onB = posted(say(a, mineB, "From a")), onA = posted(say(b, mineA, "From b"));
        var work = new ArrayList<java.util.concurrent.Callable<Integer>>(List.of(
            () -> a.browser().send(MockMvcRequestBuilders.post("/api/v1/me/delete"), "password", Visitor.PASSWORD).andReturn().getResponse().getStatus(),
            () -> b.browser().send(MockMvcRequestBuilders.post("/api/v1/me/delete"), "password", Visitor.PASSWORD).andReturn().getResponse().getStatus()));
        for (int i = 0; i < 3; i++) {
            Person p = person();
            work.add(() -> flag(p, onA).andReturn().getResponse().getStatus());
            work.add(() -> flag(new Person(copy(p.browser()), p.id()), onB).andReturn().getResponse().getStatus());
        }
        AtomicInteger n = new AtomicInteger();
        List<Integer> answers = Visitor.together(work.size(), () -> work.get(n.getAndIncrement()).call());
        assertTrue(answers.stream().allMatch(s -> s == 204 || s == 404), answers.toString());
        assertEquals(0, count("report_comment", onA) + count("report_comment", onB));
    }

    @Test void cleaning_keeps_the_joiners_that_sinhala_needs() {
        assertEquals("ශ්‍රී ලංකා", CommentService.clean(" ශ්‍රී ලංකා\n"));
        assertEquals("a\nb\n\nc", CommentService.clean("a\rb\n \n\n\nc"));
        assertThrows(Refused.class, () -> CommentService.clean("half \ud83d"));
    }
}
