package lk.warnings.report;

import lk.warnings.OracleTest;
import lk.warnings.Visitor;
import lk.warnings.division.AreaFinder;
import lk.warnings.limit.Limits;
import lk.warnings.report.ReportService.Spot;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static lk.warnings.Visitor.newEmail;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The small steps that the tests of posting and of voting share. */
abstract class ReportSteps extends OracleTest {
    static final String MINE = "/api/v1/me/reports", ALL = "/api/v1/reports", VOTES = "/api/v1/me/votes";
    /** One degree of latitude, in metres. */
    static final double DEGREE = 111_195;
    private static final AtomicInteger NEXT = new AtomicInteger();

    record Person(Visitor browser, long id) {}

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired AreaFinder areas;
    @Autowired Limits limits;
    @Autowired ReportService service;
    @Autowired ReportRepository repository;
    @Autowired TransactionTemplate transaction;

    Person person() throws Exception {
        String email = newEmail();
        Visitor v = Visitor.signedUp(mvc, MAIL, email);
        return new Person(v, jdbc.sql("SELECT id FROM app_user WHERE email = ?").param(email).query(Long.class).single());
    }

    /** Someone whose account is older than a day, so their votes count. */
    Person voter() throws Exception {
        Person p = person();
        aged(p, 25);
        return p;
    }

    void aged(Person p, int hours) {
        assertEquals(1, owner().sql("UPDATE app_user SET created_at = SYSTIMESTAMP - NUMTODSINTERVAL(?, 'HOUR') WHERE id = ?").params(hours, p.id()).update());
    }

    ResultActions vote(Person p, long id, String vote, Spot me) throws Exception {
        return p.browser().send(put(VOTES + "/" + id), "vote", vote, "myLatitude", me.latitude(), "myLongitude", me.longitude());
    }

    /** Standing at the thing itself. */
    ResultActions vote(Person p, long id, String vote) throws Exception {
        return vote(p, id, vote, repository.spot(id).orElse(new Spot(7.2, 80.3)));
    }

    /** A place inland, more than 3 km from that of every other test, because all of them share one database. */
    static Spot fresh() {
        int n = NEXT.getAndIncrement();
        return new Spot(7.2 + n / 20 * 0.03, 80.3 + n % 20 * 0.03);
    }

    static Spot north(Spot from, double metres) {
        return new Spot(from.latitude() + metres / DEGREE, from.longitude());
    }

    static ResultActions post(Visitor v, String type, Spot pin, Spot me, long... different) throws Exception {
        return v.send(MockMvcRequestBuilders.post(MINE), "type", type, "latitude", pin.latitude(),
            "longitude", pin.longitude(), "myLatitude", me.latitude(), "myLongitude", me.longitude(), "different", different);
    }

    static ResultActions post(Visitor v, String type, Spot pin) throws Exception {
        return post(v, type, pin, pin);
    }

    static JsonNode json(ResultActions answer) throws Exception {
        return Visitor.JSON.readTree(answer.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    static long posted(ResultActions answer) throws Exception {
        return json(answer.andExpect(status().isCreated())).get("id").asLong();
    }

    /** As if ten minutes had passed since the last post. */
    void pauseIsOver(Person p) {
        limits.clear("report-pause", String.valueOf(p.id()));
    }

    /** What a guest sees of this report, or null. */
    JsonNode seen(long id) throws Exception {
        for (JsonNode r : json(mvc.perform(get(ALL)).andExpect(status().isOk())).get("reports")) if (r.get("id").asLong() == id) return r;
        return null;
    }

    int rows(long id) {
        return jdbc.sql("SELECT (SELECT COUNT(*) FROM report WHERE id = ?) + (SELECT COUNT(*) FROM report_area WHERE report_id = ?) FROM dual")
            .params(id, id).query(Integer.class).single();
    }

    void confirm(long id, int people) throws Exception {
        for (int i = 0; i < people; i++) vote(voter(), id, "SEEN").andExpect(status().isOk());
    }

    void ended(long id, int hoursAgo) {
        assertEquals(1, owner().sql("""
            UPDATE report SET posted_at = SYSTIMESTAMP - INTERVAL '3' DAY, ends_at = SYSTIMESTAMP - NUMTODSINTERVAL(?, 'HOUR') WHERE id = ?""")
            .params(hoursAgo, id).update());
    }

    Visitor copy(Visitor v) throws Exception {
        Visitor same = new Visitor(mvc);
        same.cookies.putAll(v.cookies);
        return same;
    }
}
