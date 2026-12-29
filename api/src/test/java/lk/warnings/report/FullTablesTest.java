package lk.warnings.report;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** An almost empty table is always fast. This one has 3 times the people and warnings the site is made for. */
class FullTablesTest extends ReportSteps {
    @Autowired ReviewRepository reviews;
    @Autowired Blocks blocks;
    @Autowired CommentRepository comments;
    @Autowired FollowRepository follows;

    @AfterAll static void empty_again() {
        owner().sql("DELETE FROM report WHERE sample = 1").update();
        owner().sql("DELETE FROM app_user WHERE sample = 1").update();
        // The other tests start without these numbers. With them Oracle takes a table that has grown since for a small one.
        owner().sql("BEGIN DBMS_STATS.DELETE_SCHEMA_STATS(USER); END;").update();
    }

    /** What Oracle really did, from its own memory, also inside report_rules. */
    @Test void no_query_of_the_site_reads_a_whole_table() throws Exception {
        try (var file = FullTablesTest.class.getResourceAsStream("/full-tables.sql")) {
            owner().sql(new String(file.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "").replace("{people}", "3000").replace("{active}", "10")).update();
        }
        assertEquals(30_000, jdbc.sql("SELECT COUNT(*) FROM report WHERE sample = 1").query(Integer.class).single());
        // Not two fixed ones: a blocked person may not post or vote.
        List<Long> free = owner().sql("SELECT id FROM app_user WHERE email LIKE 'load%' AND blocked_at IS NULL ORDER BY id FETCH FIRST 2 ROWS ONLY").query(Long.class).list();
        long someone = free.get(0), poster = free.get(1);
        JdbcClient system = system();
        system.sql("ALTER SYSTEM FLUSH SHARED_POOL").update();

        assertEquals(50, reviews.open(Long.MAX_VALUE).size() - 1);
        assertEquals(50, reviews.hidden(Long.MAX_VALUE).size() - 1);
        assertEquals(200, reviews.news().size());
        assertEquals(60, blocks.all().size());
        assertEquals(50, comments.flagged(Long.MAX_VALUE).size() - 1);
        assertTrue(comments.waiting() >= 1700, "Reported: " + comments.waiting());
        assertEquals(200, comments.news().size());
        transaction.executeWithoutResult(t -> comments.told(comments.news()));
        assertFalse(blocks.has(someone));
        repository.of(someone);
        repository.votesOf(someone);
        repository.flagsOf(someone);
        var posted = transaction.execute(t -> repository.post(poster, Report.Type.FLOOD, BigDecimal.valueOf(6.2), BigDecimal.valueOf(81.2), List.of("LK-1103"), List.of()));
        assertNotNull(posted.id(), "The post was refused: " + posted);
        long id = posted.id();
        assertEquals(ReportRepository.Voted.COUNTED, transaction.execute(t -> repository.vote(someone, id, Report.Vote.SEEN)));
        transaction.executeWithoutResult(t -> repository.flag(someone, id));
        assertEquals(FollowRepository.Followed.FOLLOWED, follows.follow(someone, id, "en"));
        assertTrue(follows.of(someone).contains(id));
        assertEquals(FollowRepository.AT_ONCE, follows.due().size());
        var follower = follows.due().get(0);
        assertTrue(follows.claim(follower));
        assertTrue(follows.news(follower).isPresent());
        follows.failed(follower, FollowRepository.Change.CONFIRMED);
        follows.told(follower, FollowRepository.Change.CONFIRMED);
        follows.unfollow(someone, id);
        long said = transaction.execute(t -> comments.say(poster, id, "It is getting worse")).id();
        long mine = transaction.execute(t -> comments.say(someone, id, "I see it too")).id();
        assertEquals(2, comments.of(id, Long.MAX_VALUE).size());
        assertEquals(List.of(mine), comments.by(someone, id));
        assertEquals(ReportRepository.Flagged.FLAGGED, transaction.execute(t -> comments.flag(someone, said)));
        assertEquals(List.of(said), comments.flaggedBy(someone, id));
        assertEquals(Boolean.TRUE, transaction.execute(t -> comments.unsay(someone, mine)));
        assertEquals(Boolean.TRUE, transaction.execute(t -> comments.delete(said)));
        transaction.executeWithoutResult(t -> repository.withdraw(poster, id));
        transaction.executeWithoutResult(t -> assertEquals(ReviewRepository.Banned.BLOCKED, reviews.block(poster)));
        transaction.executeWithoutResult(t -> assertTrue(reviews.unblock(poster)));
        transaction.executeWithoutResult(t -> reviews.hide(id));
        transaction.executeWithoutResult(t -> repository.forget(someone));

        // Everything at once took nearly the 8 seconds after which the API gives up, and would then never have caught up.
        int before = jdbc.sql("SELECT COUNT(*) FROM report").query(Integer.class).single();
        repository.removeOld();
        assertEquals(5000, before - jdbc.sql("SELECT COUNT(*) FROM report").query(Integer.class).single());

        String look = """
            SELECT DISTINCT p.object_name || ': ' || SUBSTR(REGEXP_REPLACE(s.sql_text, '\\s+', ' '), 1, 200) FROM v$sql s
            JOIN v$sql_plan p ON p.sql_id = s.sql_id AND p.child_number = s.child_number
            WHERE s.parsing_schema_name IN ('WARNINGS', 'WARNINGS_APP') AND p.object_owner = 'WARNINGS' AND p.options LIKE ?
              AND p.object_name IN ('REPORT', 'REPORT_AREA', 'REPORT_VOTE', 'APP_USER', 'REPORT_COMMENT', 'COMMENT_FLAG', 'REPORT_FOLLOW')
              AND s.sql_text NOT LIKE '%dbms_stats%' AND s.sql_text NOT LIKE '%OPT_DYN_SAMP%'""";
        List<String> whole = system.sql(look).param("FULL%").query(String.class).list().stream()
            // These may. The list of active reports needs a tenth of them, every 5 seconds. "Is it this one?" measures some hundred, and a
            // deleted account looks for everything it touched: both seldom, and about a tenth of a second.
            // The cleaning up looks at every one once an hour. Who is blocked is asked by the admin only, and there are few people.
            .filter(q -> !q.contains("THEN 'CLEARED'") && !q.contains("REPORT_RULES.METRES") && !q.contains("SELECT REPORT_ID FROM REPORT_FLAG") && !q.startsWith("REPORT: DELETE FROM REPORT R WHERE ROWNUM")
                && !q.contains("FROM app_user WHERE blocked_at IS NOT NULL")
                // Everyone who wants emails is compared with the state of now, once a minute. That table has only warnings of the last day.
                && !(q.startsWith("REPORT_FOLLOW: ") && q.contains("f.told, f.not_before"))
                // Part of the cleaning up, once an hour.
                && !q.contains("DELETE FROM REPORT_FOLLOW F WHERE EXISTS")).toList();
        assertEquals(List.of(), whole);
        assertTrue(system.sql(look).param("BY INDEX ROWID%").query(String.class).list().size() > 8, "The queries were not found, so this proves nothing");
    }

    /** An Oracle account that may look at plans. */
    private static JdbcClient system() {
        var database = ownerDatabase();
        database.setUsername("system");
        return JdbcClient.create(database);
    }

    @Test void the_list_is_sent_zipped_to_who_can_read_that() throws Exception {
        mvc.perform(get(ALL).header("Accept-Encoding", "br, gzip")).andExpect(status().isOk()).andExpect(header().string("Content-Encoding", "gzip"))
            .andExpect(header().string("Vary", org.hamcrest.Matchers.containsString("Accept-Encoding"))).andExpect(content().contentTypeCompatibleWith("application/json"));
        for (String no : List.of("br", "gzip;q=0", "gzip; q=0.0, br"))
            mvc.perform(MockMvcRequestBuilders.get(ALL).header("Accept-Encoding", no)).andExpect(header().doesNotExist("Content-Encoding")).andExpect(jsonPath("$.live").exists());
    }
}
