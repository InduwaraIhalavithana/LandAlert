package lk.warnings.report;

import lk.warnings.Visitor;
import lk.warnings.report.Report.Vote;
import lk.warnings.report.ReportRepository.Voted;
import lk.warnings.report.ReportService.Spot;
import lk.warnings.web.Refused;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static lk.warnings.Visitor.PASSWORD;
import static lk.warnings.Visitor.together;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Votes and what they do to a report. The numbers of section 5 of the requirements are typed again here on purpose. */
@ExtendWith(OutputCaptureExtension.class)
class VoteTest extends ReportSteps {
    private long flood() throws Exception {
        return posted(post(person().browser(), "FLOOD", fresh()));
    }

    private void votes(long id, String vote, int people) throws Exception {
        for (int i = 0; i < people; i++) vote(voter(), id, vote).andExpect(status().isOk()).andExpect(jsonPath("$.counts").value(true));
    }

    private void is(long id, String state, int confirmations) throws Exception {
        JsonNode r = seen(id);
        assertNotNull(r, "Nobody sees it any more");
        assertEquals(state + " " + confirmations, r.get("state").asString() + " " + r.get("confirmations").asInt());
    }

    /** As if everything about this report had happened earlier. */
    private void earlier(long id, int minutes) {
        String all = "";
        for (String c : List.of("posted_at", "last_confirmed_at", "confirmed_at", "disputed_at", "cleared_at", "ends_at"))
            all += (all.isEmpty() ? "" : ", ") + c + " = " + c + " - NUMTODSINTERVAL(" + minutes + ", 'MINUTE')";
        assertEquals(1, owner().sql("UPDATE report SET " + all + " WHERE id = ?").param(id).update());
    }

    /** Read from the table, so also right after {@link #earlier}. */
    private long minutesLeft(long id) {
        Instant end = repository.active().stream().filter(r -> r.id() == id).findFirst().orElseThrow().endsAt();
        return Math.round(Duration.between(Instant.now(), end).toSeconds() / 60.0);
    }

    private int voteRows(long id) {
        return jdbc.sql("SELECT COUNT(*) FROM report_vote WHERE report_id = ?").param(id).query(Integer.class).single();
    }

    private void deleteAccount(Person p) throws Exception {
        p.browser().send(MockMvcRequestBuilders.post("/api/v1/me/delete"), "password", PASSWORD).andExpect(status().isNoContent());
    }

    // ---- confirming ----

    @Test void three_people_confirm_a_report_and_everyone_sees_it_at_once() throws Exception {
        long id = flood();
        votes(id, "SEEN", 2);
        is(id, "NEW", 2);
        assertFalse(seen(id).get("lastConfirmedAt").isNull());
        votes(id, "SEEN", 1);
        is(id, "CONFIRMED", 3);
    }

    @Test void a_confirmed_report_stays_confirmed_when_votes_change() throws Exception {
        long id = flood();
        Person one = voter();
        vote(one, id, "SEEN").andExpect(status().isOk());
        votes(id, "SEEN", 2);
        vote(one, id, "CLEARED").andExpect(status().isOk());
        is(id, "CONFIRMED", 2);
        assertEquals(3, voteRows(id), "A changed vote is still one vote");
        one.browser().send(get(VOTES)).andExpect(content().json("[{\"report\":" + id + ",\"vote\":\"CLEARED\",\"counts\":true}]"));
        person().browser().send(get(VOTES)).andExpect(content().json("[]"));
    }

    @Test void a_confirmation_starts_the_time_again_but_only_once_for_each_person() throws Exception {
        for (var type : List.of(List.of("FLOOD", 360), List.of("POWER", 180))) {
            int all = (int) type.get(1);
            long id = posted(post(person().browser(), (String) type.get(0), fresh()));
            Person one = voter();
            earlier(id, 60);
            assertEquals(all - 60, minutesLeft(id));
            vote(one, id, "SEEN").andExpect(status().isOk());
            assertEquals(all, minutesLeft(id));
            earlier(id, 60);
            for (String again : List.of("SEEN", "NOT_TRUE", "SEEN", "CLEARED", "SEEN")) vote(one, id, again).andExpect(status().isOk());
            assertEquals(all - 60, minutesLeft(id));
            assertEquals(60, Math.round(Duration.between(Instant.parse(seen(id).get("lastConfirmedAt").asString()), Instant.now()).toSeconds() / 60.0));
            is(id, "NEW", 1);
            votes(id, "SEEN", 1);
            assertEquals(all, minutesLeft(id));
        }
    }

    // ---- who may vote ----

    @Test void my_own_report_cannot_be_confirmed_or_disputed_by_me() throws Exception {
        Person p = person();
        aged(p, 25);
        long id = posted(post(p.browser(), "FLOOD", fresh()));
        for (String own : List.of("SEEN", "NOT_TRUE")) vote(p, id, own).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("OWN_REPORT"));
        assertEquals(0, voteRows(id));
        is(id, "NEW", 0);
    }

    @Test void only_people_nearby_can_vote() throws Exception {
        long id = flood();
        Person p = voter();
        Spot pin = repository.spot(id).orElseThrow();
        for (String vote : List.of("SEEN", "NOT_TRUE", "CLEARED")) for (Spot far : List.of(north(pin, 2010), new Spot(0, 0), new Spot(1e300, 1e300)))
            vote(p, id, vote, far).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("TOO_FAR"));
        p.browser().send(put(VOTES + "/" + id), "vote", "SEEN", "myLatitude", "NaN", "myLongitude", "NaN").andExpect(status().is4xxClientError());
        assertEquals(0, voteRows(id));
        vote(p, id, "SEEN", north(pin, 1990)).andExpect(status().isOk());
    }

    /** The first 24 hours of an account: the vote is kept and never counts, whatever happens to it later. */
    @Test void a_vote_of_a_new_account_never_counts() throws Exception {
        Person poster = person(), early = person();
        long id = posted(post(poster.browser(), "FLOOD", fresh()));
        earlier(id, 60);
        aged(early, 23);
        vote(early, id, "SEEN").andExpect(status().isOk()).andExpect(jsonPath("$.counts").value(false));
        is(id, "NEW", 0);
        assertTrue(seen(id).get("lastConfirmedAt").isNull());
        assertEquals(300, minutesLeft(id));
        early.browser().send(get(VOTES)).andExpect(jsonPath("$[0].counts").value(false));
        aged(early, 48);
        for (String later : List.of("SEEN", "NOT_TRUE", "SEEN")) vote(early, id, later).andExpect(jsonPath("$.counts").value(false));
        is(id, "NEW", 0);
        assertEquals(300, minutesLeft(id));
        for (String vote : List.of("NOT_TRUE", "CLEARED")) for (int i = 0; i < 3; i++) vote(person(), id, vote).andExpect(jsonPath("$.counts").value(false));
        is(id, "NEW", 0);
        poster.browser().send(delete(MINE + "/" + id)).andExpect(status().isNoContent());   // nobody whose vote counts has confirmed it
        assertEquals(0, voteRows(id));
        vote(early, flood(), "SEEN").andExpect(jsonPath("$.counts").value(true));   // only that one report
    }

    @Test void voting_needs_a_sign_in_and_our_own_token() throws Exception {
        long id = flood();
        vote(new Person(new Visitor(mvc), 0), id, "SEEN").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.reason").value("SIGNED_OUT"));
        Person p = voter();
        p.browser().cookies.remove("XSRF-TOKEN");
        vote(p, id, "SEEN").andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("BAD_TOKEN"));
        assertEquals(0, voteRows(id));
    }

    @Test void nobody_can_vote_as_someone_else() throws Exception {
        long id = flood();
        Person p = person(), other = voter();
        Spot pin = repository.spot(id).orElseThrow();
        p.browser().send(put(VOTES + "/" + id + "?userId=" + other.id()), "vote", "SEEN", "myLatitude", pin.latitude(), "myLongitude", pin.longitude(),
            "userId", other.id(), "user", other.id(), "counts", true, "confirmations", 99, "state", "CONFIRMED").andExpect(jsonPath("$.counts").value(false));
        assertEquals(p.id(), jdbc.sql("SELECT user_id FROM report_vote WHERE report_id = ?").param(id).query(Long.class).single());
        is(id, "NEW", 0);
    }

    // ---- disputed ----

    @Test void three_not_true_and_more_than_the_confirmations_make_it_disputed_for_an_hour() throws Exception {
        long id = flood();
        votes(id, "NOT_TRUE", 2);
        is(id, "NEW", 0);
        assertEquals(360, minutesLeft(id));
        votes(id, "NOT_TRUE", 1);
        is(id, "DISPUTED", 0);
        assertEquals(60, minutesLeft(id));
        earlier(id, 20);
        votes(id, "NOT_TRUE", 1);
        assertEquals(40, minutesLeft(id), "One more does not start the hour again");
        votes(id, "SEEN", 1);
        is(id, "DISPUTED", 1);
        assertEquals(40, minutesLeft(id), "Nor does a confirmation that is not enough");
    }

    @Test void when_the_confirmations_catch_up_the_dispute_is_over() throws Exception {
        long id = flood();
        votes(id, "SEEN", 2);
        votes(id, "NOT_TRUE", 3);
        is(id, "DISPUTED", 2);
        votes(id, "SEEN", 1);
        is(id, "CONFIRMED", 3);
        assertEquals(360, minutesLeft(id));
        votes(id, "NOT_TRUE", 1);
        is(id, "DISPUTED", 3);
        assertEquals(60, minutesLeft(id));
    }

    @Test void a_report_is_not_confirmed_while_it_is_disputed() throws Exception {
        long id = flood();
        votes(id, "NOT_TRUE", 4);
        votes(id, "SEEN", 3);
        is(id, "DISPUTED", 3);
        assertNull(jdbc.sql("SELECT confirmed_at FROM report WHERE id = ?").param(id).query().singleRow().get("CONFIRMED_AT"));
        votes(id, "SEEN", 1);
        is(id, "CONFIRMED", 4);
    }

    @Test void one_vote_can_end_a_dispute_confirm_and_clear_at_once() throws Exception {
        long id = flood();
        Person last = voter();
        vote(last, id, "NOT_TRUE").andExpect(status().isOk());
        votes(id, "NOT_TRUE", 3);
        votes(id, "SEEN", 3);
        votes(id, "CLEARED", 2);
        is(id, "DISPUTED", 3);
        vote(last, id, "CLEARED").andExpect(status().isOk());
        is(id, "CLEARED", 3);
        assertEquals(60, minutesLeft(id));
        assertNotNull(jdbc.sql("SELECT confirmed_at FROM report WHERE id = ?").param(id).query().singleRow().get("CONFIRMED_AT"));
    }

    @Test void a_dispute_taken_back_gives_the_old_end_back() throws Exception {
        long id = flood();
        votes(id, "NOT_TRUE", 2);
        Person third = voter();
        vote(third, id, "NOT_TRUE").andExpect(status().isOk());
        earlier(id, 30);
        assertEquals(30, minutesLeft(id));
        vote(third, id, "CLEARED").andExpect(status().isOk());
        is(id, "NEW", 0);
        assertEquals(330, minutesLeft(id));
    }

    @Test void disputed_or_cleared_never_makes_it_last_longer() throws Exception {
        for (String vote : List.of("NOT_TRUE", "CLEARED")) {
            long id = flood();
            earlier(id, 330);
            votes(id, vote, 3);
            assertEquals(30, minutesLeft(id));
        }
    }

    // ---- cleared ----

    @Test void three_cleared_votes_end_it_within_an_hour_and_it_is_final() throws Exception {
        long id = flood();
        Person first = voter(), late = voter();
        votes(id, "SEEN", 3);
        vote(first, id, "CLEARED").andExpect(status().isOk());
        votes(id, "CLEARED", 1);
        is(id, "CONFIRMED", 3);
        votes(id, "CLEARED", 1);
        is(id, "CLEARED", 3);
        assertEquals(60, minutesLeft(id));
        vote(first, id, "CLEARED").andExpect(status().isOk());   // the same vote again, as after a lost answer
        vote(first, id, "SEEN").andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("REPORT_CLEARED"));
        vote(late, id, "SEEN").andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("REPORT_CLEARED"));
        is(id, "CLEARED", 3);
        earlier(id, 61);
        vote(late, id, "SEEN").andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_REPORT"));
        first.browser().send(get(VOTES)).andExpect(content().json("[]"));
    }

    @Test void the_poster_alone_can_clear_it_until_someone_confirms() throws Exception {
        Person p = person();
        long alone = posted(post(p.browser(), "FLOOD", fresh()));
        vote(voter(), alone, "NOT_TRUE").andExpect(status().isOk());
        vote(p, alone, "CLEARED").andExpect(status().isOk()).andExpect(jsonPath("$.counts").value(true));
        is(alone, "CLEARED", 0);

        Person q = voter(), confirmer = voter();
        long id = posted(post(q.browser(), "FLOOD", fresh()));
        vote(confirmer, id, "SEEN").andExpect(status().isOk());
        vote(confirmer, id, "NOT_TRUE").andExpect(status().isOk());   // the count is 0 again, but it was confirmed
        is(id, "NEW", 0);
        q.browser().send(delete(MINE + "/" + id)).andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("REPORT_STAYS"));
        vote(q, id, "CLEARED").andExpect(status().isOk());
        is(id, "NEW", 0);
        votes(id, "CLEARED", 2);   // the poster is one of the three
        is(id, "CLEARED", 0);
    }

    @Test void the_same_can_be_posted_again_where_it_was_cleared() throws Exception {
        Person p = person();
        Spot pin = fresh();
        long id = posted(post(p.browser(), "FLOOD", pin));
        post(person().browser(), "FLOOD", pin).andExpect(status().isConflict());
        vote(p, id, "CLEARED").andExpect(status().isOk());
        long again = posted(post(person().browser(), "FLOOD", pin));
        is(id, "CLEARED", 0);
        is(again, "NEW", 0);
    }

    // ---- at the same moment ----

    @Test void eight_people_at_once_all_count() throws Exception {
        long id = flood();
        List<Person> people = new ArrayList<>();
        for (int i = 0; i < 8; i++) people.add(voter());
        AtomicInteger next = new AtomicInteger();
        List<Integer> answers = together(8, () -> vote(people.get(next.getAndIncrement()), id, "SEEN").andReturn().getResponse().getStatus());
        assertEquals(List.of(200, 200, 200, 200, 200, 200, 200, 200), answers);
        is(id, "CONFIRMED", 8);
    }

    @Test void one_person_voting_ten_times_at_once_counts_once() throws Exception {
        long id = flood();
        Person p = voter();
        List<Person> tabs = new ArrayList<>();
        for (int i = 0; i < 10; i++) tabs.add(new Person(copy(p.browser()), p.id()));
        AtomicInteger next = new AtomicInteger();
        List<Integer> answers = together(10, () -> vote(tabs.get(next.getAndIncrement()), id, "SEEN").andReturn().getResponse().getStatus());
        assertTrue(answers.stream().allMatch(a -> a == 200), answers.toString());
        assertEquals(1, voteRows(id));
        is(id, "NEW", 1);
    }

    /** Either the vote is first and the report stays, or the deletion is first and there is nothing to vote on. */
    @Test void a_vote_and_a_deletion_at_once_never_both_work() throws Exception {
        for (int i = 0; i < 5; i++) {
            Person poster = person(), voter = voter();
            long id = posted(post(poster.browser(), "FLOOD", fresh()));
            Spot pin = repository.spot(id).orElseThrow();
            AtomicInteger next = new AtomicInteger();
            List<Integer> answers = together(2, () -> (next.getAndIncrement() == 0 ? vote(voter, id, "SEEN", pin)
                : poster.browser().send(delete(MINE + "/" + id))).andReturn().getResponse().getStatus()).stream().sorted().toList();
            assertTrue(answers.equals(List.of(200, 409)) || answers.equals(List.of(204, 404)), answers.toString());
        }
    }

    // ---- limits and input ----

    @Test void voting_again_and_again_is_stopped() throws Exception {
        Person p = voter();
        long id = flood();
        for (int i = 0; i < 60; i++) vote(p, id, "SEEN", new Spot(0, 0)).andExpect(status().isForbidden());
        vote(p, id, "SEEN").andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
        vote(voter(), id, "SEEN").andExpect(status().isOk());
    }

    @Test void broken_votes_get_a_short_4xx(CapturedOutput log) throws Exception {
        long id = flood();
        Person p = voter();
        String here = ",\"myLatitude\":7.2,\"myLongitude\":80.3}";
        for (String body : List.of("", "{", "null", "[]", "{\"vote\":null" + here, "{\"vote\":\"seen\"" + here, "{\"vote\":\"COUNTED\"" + here,
            "{\"vote\":\"' OR 1=1 --\"" + here, "{\"vote\":\"SEEN\"}", "{\"vote\":\"SEEN\",\"myLatitude\":7.2}")) {
            var answer = p.browser().send(put(VOTES + "/" + id).contentType("application/json").content(body))
                .andExpect(status().isBadRequest()).andReturn().getResponse();
            assertTrue(answer.getContentAsString().length() < 300 && !answer.getContentAsString().contains("Exception"), answer.getContentAsString());
        }
        for (String wrong : List.of("x", "1 OR 1=1", "1'--", "99999999999999999999"))
            p.browser().send(put(VOTES + "/{id}", wrong), "vote", "SEEN", "myLatitude", 7.2, "myLongitude", 80.3).andExpect(status().isBadRequest());
        for (long none : List.of(-1L, Long.MAX_VALUE)) vote(p, none, "SEEN").andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_REPORT"));
        assertEquals(0, voteRows(id));
        assertFalse(log.getAll().contains("Request failed") || log.getAll().contains("ORA-"), "Something was treated as our own fault");
    }

    @Test void where_the_voter_is_is_not_stored_answered_or_logged(CapturedOutput log) throws Exception {
        long id = flood();
        Person p = voter();
        Spot pin = repository.spot(id).orElseThrow(), me = new Spot(pin.latitude() + 0.004321, pin.longitude() + 0.005678);
        String made = vote(p, id, "SEEN", me).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String rows = jdbc.sql("SELECT * FROM report_vote WHERE report_id = ?").param(id).query().singleRow().toString()
            + jdbc.sql("SELECT * FROM report WHERE id = ?").param(id).query().singleRow();
        for (String text : List.of(made, rows, seen(id).toString(), log.getAll())) for (double secret : List.of(me.latitude(), me.longitude()))
            assertFalse(text.contains(String.valueOf(secret).substring(0, 6)), "Where the person is, is in: " + text.substring(0, Math.min(300, text.length())));
    }

    // ---- the account and the database ----

    @Test void votes_of_deleted_accounts_still_count_without_the_person() throws Exception {
        long id = flood();
        List<Person> people = List.of(voter(), voter(), voter());
        for (Person p : people) vote(p, id, "SEEN").andExpect(status().isOk());
        for (Person p : people) deleteAccount(p);
        is(id, "CONFIRMED", 3);
        assertEquals(3, jdbc.sql("SELECT COUNT(*) FROM report_vote WHERE report_id = ? AND user_id IS NULL").param(id).query(Integer.class).single());
        votes(id, "SEEN", 1);
        is(id, "CONFIRMED", 4);
        // A request that was already past the sign-in check when the account went.
        Spot pin = repository.spot(id).orElseThrow();
        assertEquals(401, assertThrows(Refused.class, () -> service.vote(people.get(0).id(), id, Vote.SEEN, pin)).getStatusCode().value());
    }

    @Test void a_report_that_was_confirmed_stays_when_its_poster_goes_also_when_the_count_is_0_again() throws Exception {
        Person p = person(), confirmer = voter();
        long id = posted(post(p.browser(), "FLOOD", fresh()));
        vote(confirmer, id, "SEEN").andExpect(status().isOk());
        vote(confirmer, id, "NOT_TRUE").andExpect(status().isOk());
        deleteAccount(p);
        is(id, "NEW", 0);
    }

    /** The vote is saved but not yet committed when the deletion starts, so the deletion has to wait for it. */
    @Test void a_vote_made_while_the_account_goes_does_not_keep_the_person() throws Exception {
        Person p = voter();
        long id = flood();
        CompletableFuture<Integer> deletion = new CompletableFuture<>();
        transaction.executeWithoutResult(t -> {
            assertEquals(Voted.COUNTED, repository.vote(p.id(), id, Vote.SEEN));
            CompletableFuture.runAsync(() -> {
                try {
                    deletion.complete(p.browser().send(MockMvcRequestBuilders.post("/api/v1/me/delete"),
                        "password", PASSWORD).andReturn().getResponse().getStatus());
                } catch (Exception e) {
                    deletion.completeExceptionally(e);
                }
            });
            assertThrows(TimeoutException.class, () -> deletion.get(2, TimeUnit.SECONDS), "It did not wait");
        });
        assertEquals(204, deletion.get(20, TimeUnit.SECONDS));
        assertNull(jdbc.sql("SELECT user_id FROM report_vote WHERE report_id = ?").param(id).query().singleRow().get("USER_ID"));
    }

    /** Each deletion touches the other's vote. Without a fixed order of the locks, Oracle ends one of them with an error now and then. */
    @Test void two_people_who_voted_on_each_others_reports_can_go_at_once() throws Exception {
        for (int i = 0; i < 5; i++) {
            Person a = person(), b = person();
            long ofA = posted(post(a.browser(), "FLOOD", fresh())), ofB = posted(post(b.browser(), "FLOOD", fresh()));
            vote(a, ofB, "NOT_TRUE").andExpect(status().isOk());
            vote(b, ofA, "NOT_TRUE").andExpect(status().isOk());
            AtomicInteger next = new AtomicInteger();
            assertEquals(List.of(204, 204), together(2, () -> (next.getAndIncrement() == 0 ? a : b).browser()
                .send(MockMvcRequestBuilders.post("/api/v1/me/delete"), "password", PASSWORD).andReturn().getResponse().getStatus()));
            assertEquals(0, rows(ofA) + rows(ofB) + voteRows(ofA) + voteRows(ofB));
        }
    }

    @Test void the_database_itself_refuses_a_second_or_broken_vote() throws Exception {
        long id = flood();
        Person p = voter();
        vote(p, id, "SEEN").andExpect(status().isOk());
        for (String values : List.of(id + ", " + p.id() + ", 'CLEARED', 1", id + ", NULL, 'OTHER', 1", id + ", NULL, 'SEEN', 2", "-1, NULL, 'SEEN', 1", id + ", -1, 'SEEN', 1"))
            assertThrows(DataAccessException.class, () -> owner().sql("INSERT INTO report_vote (report_id, user_id, vote, counts) VALUES (" + values + ")").update(), values);
        assertEquals(1, voteRows(id));
    }
}
