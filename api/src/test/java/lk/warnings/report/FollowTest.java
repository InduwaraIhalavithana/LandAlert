package lk.warnings.report;

import lk.warnings.Visitor;
import lk.warnings.report.FollowRepository.Change;
import lk.warnings.report.FollowRepository.Follower;
import lk.warnings.report.FollowRepository.News;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Notify me": who gets which email, and when. */
@ExtendWith(OutputCaptureExtension.class)
class FollowTest extends ReportSteps {
    private static final String FOLLOWS = "/api/v1/me/follows";

    @Autowired FollowNews news;
    @Autowired FollowRepository follows;
    @Autowired ReviewRepository reviews;
    @Autowired JavaMailSenderImpl mailServer;

    /** So that a test never sends what an earlier one left. */
    @BeforeEach void nobody_waits() {
        owner().sql("DELETE FROM report_follow").update();
    }

    private static ResultActions follow(Person p, long id, String language) throws Exception {
        return p.browser().send(put(FOLLOWS + "/" + id), "language", language);
    }

    private static ResultActions unfollow(Person p, long id) throws Exception {
        return p.browser().send(delete(FOLLOWS + "/" + id));
    }

    private long flood(Person p) throws Exception {
        return posted(post(p.browser(), "FLOOD", fresh()));
    }

    private String email(Person p) {
        return jdbc.sql("SELECT email FROM app_user WHERE id = ?").param(p.id()).query(String.class).single();
    }

    /** Without the one with the code for signing up. */
    private int mails(Person p) throws Exception {
        return Visitor.mails(MAIL, email(p)) - 1;
    }

    private JsonNode last(Person p, int number) throws Exception {
        assertEquals(number, mails(p));
        return Visitor.mail(MAIL, email(p), number);
    }

    private void votes(long id, String vote, int people) throws Exception {
        for (int i = 0; i < people; i++) vote(person(), id, vote).andExpect(status().isOk());
    }

    /** As if so many minutes had passed since the last email. */
    private void minutesPass(int minutes) {
        owner().sql("UPDATE report_follow SET not_before = not_before - NUMTODSINTERVAL(?, 'MINUTE')").param(minutes).update();
    }

    private void hide(long id) {
        assertEquals(ReviewRepository.Hidden.HIDDEN, transaction.execute(t -> reviews.hide(id)));
    }

    @Test void one_email_when_it_is_confirmed_with_type_area_time_and_link() throws Exception {
        Person p = person(), other = person();
        long id = flood(person());
        follow(p, id, "en").andExpect(status().isNoContent());
        news.send();
        votes(id, "SEEN", 2);
        news.send();
        assertEquals(0, mails(p), "Nothing has changed yet");
        votes(id, "SEEN", 1);
        news.send();
        JsonNode mail = last(p, 1);
        String area = jdbc.sql("SELECT d.name_en FROM division d JOIN report_area a ON a.division_code = d.code WHERE a.report_id = ?").param(id).query(String.class).single();
        assertEquals("Flood in " + area + ": confirmed", mail.get("Subject").asString());
        String text = mail.get("Text").asString();
        assertTrue(text.contains("https://site.example/warnings/" + id) && text.contains("not official") && text.contains("call 117"), text);
        assertTrue(Pattern.compile("As of 20\\d\\d-\\d\\d-\\d\\d \\d\\d:\\d\\d, Sri Lanka time").matcher(text).find(), text);
        assertFalse(text.contains("sample") || text.contains("{") || text.contains("80."), text);
        assertEquals(1, mail.get("To").size());
        minutesPass(60);
        news.send();
        votes(id, "SEEN", 1);
        news.send();
        assertEquals(1, mails(p), "Told twice about the same");
        assertEquals(0, mails(other), "This one never asked for emails");
    }

    @Test void each_change_with_ten_minutes_between_and_always_the_newest_state() throws Exception {
        Person p = person();
        long id = flood(person());
        follow(p, id, "en").andExpect(status().isNoContent());
        votes(id, "SEEN", 3);
        news.send();
        votes(id, "NOT_TRUE", 4);
        minutesPass(9);
        news.send();
        assertEquals(1, mails(p), "Too soon after the last one");
        minutesPass(1);
        news.send();
        assertTrue(last(p, 2).get("Subject").asString().endsWith(": disputed"));
        votes(id, "SEEN", 1);   // 4 against 4: confirmed again
        minutesPass(10);
        news.send();
        assertTrue(last(p, 3).get("Subject").asString().endsWith(": confirmed"));
        votes(id, "NOT_TRUE", 1);
        votes(id, "CLEARED", 3);   // disputed and cleared before the next look: only the last is sent
        minutesPass(10);
        news.send();
        JsonNode mail = last(p, 4);
        assertTrue(mail.get("Subject").asString().endsWith(": cleared"));
        assertTrue(mail.get("Text").asString().contains("does not mean there is no danger"));
        hide(id);
        minutesPass(10);
        news.send();
        mail = last(p, 5);
        assertTrue(mail.get("Subject").asString().endsWith(": hidden"));
        assertFalse(mail.get("Text").asString().contains("http"), "Its page is gone");
    }

    @Test void there_and_back_between_two_looks_is_no_news() throws Exception {
        Person p = person();
        long id = flood(person());
        votes(id, "SEEN", 3);
        follow(p, id, "en").andExpect(status().isNoContent());
        news.send();
        assertEquals(0, mails(p), "It was confirmed when they pressed, so they know");
        votes(id, "NOT_TRUE", 4);
        votes(id, "SEEN", 1);
        news.send();
        assertEquals(0, mails(p));
    }

    @Test void pressing_again_keeps_what_is_known_and_changes_the_language() throws Exception {
        Person p = person();
        long id = flood(person());
        follow(p, id, "en").andExpect(status().isNoContent());
        votes(id, "SEEN", 3);
        follow(p, id, "si").andExpect(status().isNoContent());
        p.browser().send(get(FOLLOWS)).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0]").value(id));
        news.send();
        String subject = last(p, 1).get("Subject").asString();
        assertTrue(subject.startsWith("ගංවතුර, ") && subject.endsWith("තහවුරු කර ඇත"), subject);
        unfollow(p, id).andExpect(status().isNoContent());
        unfollow(p, id).andExpect(status().isNoContent());
        p.browser().send(get(FOLLOWS)).andExpect(jsonPath("$.length()").value(0));
        votes(id, "CLEARED", 3);
        minutesPass(10);
        news.send();
        assertEquals(1, mails(p), "They wanted no more");
    }

    @Test void nobody_can_stop_or_see_the_emails_of_somebody_else() throws Exception {
        Person p = person(), other = person();
        long id = flood(person());
        follow(p, id, "ta").andExpect(status().isNoContent());
        unfollow(other, id).andExpect(status().isNoContent());
        other.browser().send(get(FOLLOWS)).andExpect(jsonPath("$.length()").value(0));
        votes(id, "SEEN", 3);
        news.send();
        assertTrue(last(p, 1).get("Subject").asString().startsWith("வெள்ளம், "));
        assertEquals(0, mails(other));
    }

    @Test void refused_when_it_is_over_or_the_request_is_wrong() throws Exception {
        Person p = person();
        long cleared = flood(person()), ended = flood(person()), hidden = flood(person());
        votes(cleared, "CLEARED", 3);
        ended(ended, 1);
        hide(hidden);
        follow(p, cleared, "en").andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("REPORT_CLEARED"));
        for (long id : List.of(ended, hidden, 999_999_999L)) follow(p, id, "en").andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_REPORT"));
        for (String wrong : List.of("de", "", "en\r\nBcc: x@example.com")) follow(p, cleared, wrong).andExpect(status().isBadRequest());
        p.browser().send(put(FOLLOWS + "/" + cleared)).andExpect(status().isBadRequest());
        new Visitor(mvc).send(put(FOLLOWS + "/" + cleared), "language", "en").andExpect(status().isUnauthorized());
    }

    @Test void one_s_own_warning_only_after_pressing_and_a_blocked_person_may_too() throws Exception {
        Person p = person();
        long id = flood(p);
        p.browser().send(get(FOLLOWS)).andExpect(jsonPath("$.length()").value(0));
        transaction.executeWithoutResult(t -> reviews.block(p.id()));
        follow(p, id, "en").andExpect(status().isNoContent());
        votes(id, "SEEN", 3);
        news.send();
        assertEquals(1, mails(p));
        transaction.executeWithoutResult(t -> reviews.unblock(p.id()));   // another test counts the blocked ones
    }

    @Test void an_ended_one_sends_no_old_news() throws Exception {
        Person p = person();
        long confirmed = flood(person()), cleared = flood(person()), hiddenLater = flood(person()), hidden = flood(person()), old = flood(person());
        for (long id : List.of(confirmed, cleared, hiddenLater, hidden, old)) follow(p, id, "en").andExpect(status().isNoContent());
        votes(confirmed, "SEEN", 3);
        ended(confirmed, 1);
        ended(hiddenLater, 1);
        hide(hiddenLater);
        news.send();
        assertEquals(0, mails(p));
        votes(cleared, "CLEARED", 3);
        ended(cleared, 1);
        news.send();
        assertTrue(last(p, 1).get("Subject").asString().endsWith(": cleared"));
        hide(hidden);
        news.send();
        assertTrue(last(p, 2).get("Subject").asString().endsWith(": hidden"));
        votes(old, "CLEARED", 3);
        ended(old, 25);
        news.send();
        assertEquals(2, mails(p), "A day later it is no news");
    }

    @Test void many_copies_of_the_api_send_it_once() throws Exception {
        long id = flood(person());
        List<Person> all = List.of(person(), person(), person());
        for (Person p : all) follow(p, id, "en").andExpect(status().isNoContent());
        votes(id, "SEEN", 3);
        Visitor.together(8, () -> {
            news.send();
            return true;
        });
        for (Person p : all) assertEquals(1, mails(p));
    }

    @Test void with_mail_down_voting_works_and_the_email_comes_later() throws Exception {
        Person p = person();
        long id = flood(person());
        follow(p, id, "en").andExpect(status().isNoContent());
        List<Person> voters = List.of(person(), person(), person());
        int port = mailServer.getPort();
        mailServer.setPort(1);
        try {
            for (Person v : voters) vote(v, id, "SEEN").andExpect(status().isOk());
            for (int i = 0; i < 6; i++) news.send();
        } finally {
            mailServer.setPort(port);
        }
        assertEquals(0, jdbc.sql("SELECT tries FROM report_follow WHERE report_id = ?").param(id).query(Integer.class).single());
        news.send();
        assertEquals(1, mails(p));
    }

    /** An address without a domain is refused before it is sent, while the server is up. */
    @Test void one_bad_address_stops_nobody_else_and_is_given_up_after_five_tries(CapturedOutput log) throws Exception {
        Person bad = person(), good = person();
        long id = flood(person());
        follow(bad, id, "en").andExpect(status().isNoContent());
        follow(good, id, "en").andExpect(status().isNoContent());
        votes(id, "SEEN", 3);
        owner().sql("UPDATE app_user SET email = ? WHERE id = ?").params("not an address " + bad.id(), bad.id()).update();
        for (int i = 1; i <= 4; i++) {
            news.send();
            assertEquals(1, mails(good));
            assertEquals(i, jdbc.sql("SELECT tries FROM report_follow WHERE user_id = ?").param(bad.id()).query(Integer.class).single());
            news.send();
            assertEquals(i, jdbc.sql("SELECT tries FROM report_follow WHERE user_id = ?").param(bad.id()).query(Integer.class).single(), "Tried again at once");
            minutesPass(2 * i);
        }
        news.send();
        assertEquals("CONFIRMED", jdbc.sql("SELECT told FROM report_follow WHERE user_id = ?").param(bad.id()).query(String.class).single());
        assertFalse(log.getAll().contains("not an address"), "An address in the log");
    }

    @Test void whoever_stops_or_leaves_while_it_is_being_sent_is_no_problem() throws Exception {
        Person p = person();
        long id = flood(person());
        follow(p, id, "en").andExpect(status().isNoContent());
        votes(id, "SEEN", 3);
        Follower f = new Follower(id, p.id());
        assertEquals(List.of(f), follows.due());
        assertTrue(follows.claim(f));
        assertFalse(follows.claim(f), "Claimed twice");
        assertEquals(List.of(), follows.due());
        unfollow(p, id).andExpect(status().isNoContent());
        assertTrue(follows.news(f).isEmpty());
        follows.told(f, Change.CONFIRMED);
        assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM report_follow").query(Integer.class).single(), "Back again after they stopped");
        follow(p, id, "en").andExpect(status().isNoContent());
        p.browser().send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/me/delete"), "password", Visitor.PASSWORD).andExpect(status().isNoContent());
        assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM report_follow").query(Integer.class).single());
    }

    /** A sender that stopped halfway: its claim is over after two minutes. */
    @Test void a_claim_ends_by_itself() throws Exception {
        Person p = person();
        long id = flood(person());
        follow(p, id, "en").andExpect(status().isNoContent());
        votes(id, "SEEN", 3);
        assertTrue(follows.claim(new Follower(id, p.id())));
        news.send();
        assertEquals(0, mails(p));
        minutesPass(2);
        news.send();
        assertEquals(1, mails(p));
    }

    @Test void pressing_and_voting_at_the_same_moment_lose_nothing() throws Exception {
        for (int round = 0; round < 5; round++) {
            Person p = person();
            long id = flood(person());
            votes(id, "SEEN", 2);
            Person third = person();
            AtomicInteger n = new AtomicInteger();
            assertEquals(2, Visitor.together(2, () -> (n.getAndIncrement() == 0 ? follow(p, id, "en") : vote(third, id, "SEEN")).andReturn().getResponse().getStatus())
                .stream().filter(s -> s == 200 || s == 204).count());
            String told = jdbc.sql("SELECT told FROM report_follow WHERE report_id = ?").param(id).query(String.class).single();
            news.send();
            assertEquals(told.equals("NEW") ? 1 : 0, mails(p));
        }
    }

    @Test void the_marks_go_a_day_after_the_end_also_when_the_warning_stays_for_the_admin() throws Exception {
        Person p = person();
        long flagged = flood(person()), active = flood(person());
        for (long id : List.of(flagged, active)) follow(p, id, "en").andExpect(status().isNoContent());
        transaction.executeWithoutResult(t -> repository.flag(p.id(), flagged));
        ended(flagged, 25);
        repository.removeOld();
        assertEquals(1, jdbc.sql("SELECT COUNT(*) FROM report WHERE id = ?").param(flagged).query(Integer.class).single());
        assertEquals(List.of(active), jdbc.sql("SELECT report_id FROM report_follow").query(Long.class).list());
    }

    @Test void at_most_sixty_an_hour_but_stopping_always_works() throws Exception {
        Person p = person();
        long id = flood(person());
        for (int i = 0; i < FollowService.AN_HOUR; i++) limits.take("follow", String.valueOf(p.id()), 1000, java.time.Duration.ofHours(1));
        follow(p, id, "en").andExpect(status().isTooManyRequests());
        unfollow(p, id).andExpect(status().isNoContent());
    }

    @Test void the_timer_sends_too_and_never_twice_at_once() throws Exception {
        Person p = person();
        long id = flood(person());
        follow(p, id, "en").andExpect(status().isNoContent());
        votes(id, "SEEN", 3);
        for (int i = 0; i < 20; i++) news.look();
        Visitor.mail(MAIL, email(p), 1);
        assertEquals(1, mails(p));
    }

    @Test void the_api_itself_may_only_read_the_marks() {
        for (String sql : List.of("DELETE FROM report_follow", "UPDATE report_follow SET told = 'NEW'", "INSERT INTO report_follow (report_id, user_id, language, told) VALUES (1, 1, 'en', 'NEW')"))
            assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.sql(sql).update(), sql);
    }

    /** The email and the website must use the same words. */
    @Test void every_text_is_there_in_every_language() throws Exception {
        for (String language : List.of("en", "si", "ta")) {
            String site = Files.readString(Path.of("../web/src/app/i18n/" + language + ".ts")).toLowerCase(java.util.Locale.ROOT);
            for (Report.Type type : Report.Type.values()) for (Change change : Change.values()) for (boolean sample : List.of(true, false)) {
                News n = new News(change, type, "Galle", sample, language, "x@example.com");
                String subject = FollowText.in(language).subject(n), body = FollowText.in(language).body(n, Instant.now(), "LINK");
                assertFalse((subject + body).contains("{"), body);
                assertTrue(body.startsWith(subject + "\n") && body.contains("117"));
                assertEquals(change != Change.HIDDEN, body.contains("LINK"));
                String state = subject.substring(subject.lastIndexOf(": ") + 2).toLowerCase(java.util.Locale.ROOT), what = subject.split(" in Galle|, Galle")[0].toLowerCase(java.util.Locale.ROOT);
                assertTrue(site.contains("'" + what + "'"), what);
                if (change != Change.HIDDEN) assertTrue(site.contains("'" + state + "'"), state);
            }
        }
    }
}
