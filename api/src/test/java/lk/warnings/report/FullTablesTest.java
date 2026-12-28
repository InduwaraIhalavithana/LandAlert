package lk.warnings.report;

import lk.warnings.alert.AlertSteps;
import lk.warnings.report.ReportService.Spot;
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

/** An almost empty table is always fast. This one has 3 times the people, places and warnings the site is made for. */
class FullTablesTest extends ReportSteps {
    @Autowired ReviewRepository reviews;
    @Autowired Strikes strikes;
    @Autowired AlertSteps alerts;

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
        // Not two fixed ones: who got the strikes depends on the order in which Oracle reads the people, and with three strikes nobody may post or vote.
        List<Long> free = owner().sql("SELECT id FROM app_user u WHERE email LIKE 'load%' AND NOT EXISTS (SELECT 1 FROM strike s WHERE s.user_id = u.id) ORDER BY id FETCH FIRST 2 ROWS ONLY")
            .query(Long.class).list();
        long someone = free.get(0), poster = free.get(1);
        JdbcClient system = system();
        system.sql("ALTER SYSTEM FLUSH SHARED_POOL").update();

        assertEquals(50, reviews.open(Long.MAX_VALUE).size() - 1);
        assertEquals(50, reviews.hidden(Long.MAX_VALUE).size() - 1);
        assertEquals(200, reviews.news().size());
        assertTrue(strikes.blocked().isEmpty() || strikes.blocked().size() > 1);
        strikes.of(someone);
        repository.of(someone);
        repository.votesOf(someone);
        repository.flagsOf(someone);
        var posted = transaction.execute(t -> repository.post(poster, Report.Type.FLOOD, BigDecimal.valueOf(6.2), BigDecimal.valueOf(81.2), List.of("LK-1103"), List.of()));
        assertNotNull(posted.id(), "The post was refused: " + posted);
        long id = posted.id();
        repository.spot(id);
        assertEquals(ReportRepository.Voted.COUNTED, transaction.execute(t -> repository.vote(someone, id, Report.Vote.SEEN)));
        transaction.executeWithoutResult(t -> repository.flag(someone, id));
        transaction.executeWithoutResult(t -> repository.withdraw(poster, id));
        transaction.executeWithoutResult(t -> reviews.hide(id, Report.HiddenReason.MISTAKE));
        transaction.executeWithoutResult(t -> repository.forget(someone));

        // An alert about a real warning: half of the people have a device.
        owner().sql("""
            INSERT INTO device (user_id, endpoint, browser_key, secret, push_key, token_hash, language)
            SELECT id, 'https://fcm.googleapis.com/' || id, 'none', 'none', ?, 'load' || id, 'en' FROM app_user WHERE email LIKE 'load%' AND MOD(id, 2) = 0""").param(alerts.key()).update();
        owner().sql("BEGIN DBMS_STATS.GATHER_TABLE_STATS(USER, 'DEVICE'); END;").update();
        long real = posted(post(voter().browser(), "TREE", new Spot(7.7, 80.5)));
        confirm(real, 3);
        long start = System.nanoTime();
        int told = alerts.plan(jdbc.sql("SELECT id FROM alert WHERE report_id = ?").param(real).query(Long.class).single());
        assertTrue(System.nanoTime() - start < 2_000_000_000L, "Finding who is near took too long");
        // The same, asked in the simplest way.
        int near = jdbc.sql("SELECT COUNT(DISTINCT p.user_id) FROM place p JOIN device d ON d.user_id = p.user_id WHERE REPORT_RULES.METRES(p.latitude, p.longitude, 7.7, 80.5) <= 3000")
            .query(Integer.class).single();
        assertTrue(near > 0);
        assertEquals(near, told);
        alerts.ask();

        // Everything at once took nearly the 8 seconds after which the API gives up, and would then never have caught up.
        int before = jdbc.sql("SELECT COUNT(*) FROM report").query(Integer.class).single();
        repository.removeOld();
        assertEquals(5000, before - jdbc.sql("SELECT COUNT(*) FROM report").query(Integer.class).single());

        String look = """
            SELECT DISTINCT p.object_name || ': ' || SUBSTR(REGEXP_REPLACE(s.sql_text, '\\s+', ' '), 1, 200) FROM v$sql s
            JOIN v$sql_plan p ON p.sql_id = s.sql_id AND p.child_number = s.child_number
            WHERE s.parsing_schema_name IN ('WARNINGS', 'WARNINGS_APP') AND p.object_owner = 'WARNINGS' AND p.options LIKE ?
              AND p.object_name IN ('REPORT', 'REPORT_AREA', 'REPORT_VOTE', 'PLACE', 'PLACE_AREA', 'APP_USER', 'DEVICE')
              AND s.sql_text NOT LIKE '%dbms_stats%' AND s.sql_text NOT LIKE '%OPT_DYN_SAMP%'""";
        List<String> whole = system.sql(look).param("FULL%").query(String.class).list().stream()
            // These may. The list of active reports needs a tenth of them, every 5 seconds. "Is it this one?" measures some hundred, and a
            // deleted account looks for everything it touched: both seldom, and about a tenth of a second.
            // The cleaning up looks at every one once an hour.
            .filter(q -> !q.contains("THEN 'CLEARED'") && !q.contains("REPORT_RULES.METRES") && !q.contains("SELECT REPORT_ID FROM REPORT_FLAG") && !q.contains("|| id, 'none'") && !q.startsWith("REPORT: DELETE FROM REPORT WHERE ROWNUM")).toList();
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
