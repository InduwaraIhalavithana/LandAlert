package lk.warnings.report;

import org.springframework.jdbc.core.SqlOutParameter;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.SimpleJdbcCall;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.Types;
import java.util.List;
import java.util.Optional;

import static lk.warnings.report.ReportRepository.in;
import static lk.warnings.report.ReportRepository.rule;

/** Who wants an email when a warning changes. Every change is made by the database package report_rules (R__report_rules.sql). */
@Repository
class FollowRepository {
    /** GONE: the account, not the report. */
    enum Followed { FOLLOWED, CLEARED, NONE, GONE }

    /** What an email can tell. A warning that is new again after a dispute is not among them. */
    enum Change { CONFIRMED, DISPUTED, CLEARED, HIDDEN }

    /** One person and one report. */
    record Follower(long report, long user) {}

    /** All that one email needs. {@code areas}: names, in the person's language. */
    record News(Change change, Report.Type type, String areas, boolean sample, String language, String email) {}

    /** At most so many in one go, so that a code for signing up never waits long behind them. */
    static final int AT_ONCE = 200;
    /**
     * Who does not know the state of now. A dispute or a confirmation is no news once the warning has ended, and hiding one that had ended
     * already is none either: hidden_at is then later than ends_at. After a day nothing is news.
     */
    private static final String CHANGED = """
        SELECT /*+ LEADING(f) USE_NL(r) INDEX(r report_pk) */ f.report_id, f.user_id, f.language, f.told, f.not_before, r.type_code, r.sample,
          CASE WHEN r.hidden_at IS NOT NULL THEN CASE WHEN r.hidden_at <= r.ends_at THEN 'HIDDEN' END WHEN r.cleared_at IS NOT NULL THEN 'CLEARED'
            WHEN r.ends_at <= SYSTIMESTAMP THEN NULL WHEN r.disputed_at IS NOT NULL THEN 'DISPUTED' WHEN r.confirmed_at IS NOT NULL THEN 'CONFIRMED' END AS state
        FROM report_follow f JOIN report r ON r.id = f.report_id WHERE r.ends_at > SYSTIMESTAMP - INTERVAL '1' DAY""";
    private static final String DUE = "SELECT report_id AS report, user_id AS \"USER\" FROM (" + CHANGED
        + ") WHERE state <> told AND not_before <= SYSTIMESTAMP ORDER BY not_before, report_id, user_id FETCH FIRST " + AT_ONCE + " ROWS ONLY";
    private static final String ONE = """
        SELECT c.state, c.type_code, c.sample, c.language, u.email,
          (SELECT LISTAGG(CASE c.language WHEN 'si' THEN d.name_si WHEN 'ta' THEN d.name_ta ELSE d.name_en END, ', ') WITHIN GROUP (ORDER BY d.code)
           FROM report_area a JOIN division d ON d.code = a.division_code WHERE a.report_id = c.report_id) AS areas
        FROM (""" + CHANGED + " AND f.report_id = ? AND f.user_id = ?) c JOIN app_user u ON u.id = c.user_id WHERE c.state <> c.told";

    private final JdbcClient jdbc;
    private final SimpleJdbcCall follow, unfollow, claim, told, failed;

    FollowRepository(JdbcClient jdbc, DataSource database) {
        this.jdbc = jdbc;
        follow = rule(database, "follow", in("p_user", Types.NUMERIC), in("p_id", Types.NUMERIC), in("p_language", Types.VARCHAR), new SqlOutParameter("p_result", Types.VARCHAR));
        unfollow = rule(database, "unfollow", in("p_user", Types.NUMERIC), in("p_id", Types.NUMERIC));
        claim = rule(database, "claim_follower", in("p_user", Types.NUMERIC), in("p_id", Types.NUMERIC), new SqlOutParameter("p_mine", Types.NUMERIC));
        told = rule(database, "told_follower", in("p_user", Types.NUMERIC), in("p_id", Types.NUMERIC), in("p_state", Types.VARCHAR));
        failed = rule(database, "follower_failed", in("p_user", Types.NUMERIC), in("p_id", Types.NUMERIC), in("p_state", Types.VARCHAR));
    }

    /** The active reports this person wants emails about. */
    List<Long> of(long user) {
        return jdbc.sql("SELECT /*+ LEADING(f) USE_NL(r) INDEX(r report_pk) */ f.report_id FROM report_follow f JOIN report r ON r.id = f.report_id WHERE f.user_id = ? AND r.ends_at > SYSTIMESTAMP ORDER BY f.report_id DESC")
            .param(user).query(Long.class).list();
    }

    Followed follow(long user, long id, String language) {
        String result = (String) follow.execute(user, id, language).get("p_result");
        return result == null ? Followed.GONE : Followed.valueOf(result);
    }

    void unfollow(long user, long id) {
        unfollow.execute(user, id);
    }

    /** Who has to get an email now, longest waiting first. */
    List<Follower> due() {
        return jdbc.sql(DUE).query((row, n) -> new Follower(row.getLong("report"), row.getLong("user"))).list();
    }

    /** False when somebody else is sending it, or when it is not time yet. */
    boolean claim(Follower f) {
        return claim.execute(f.user(), f.report()).get("p_mine") instanceof Number mine && mine.intValue() == 1;
    }

    /** As it is now. Empty when there is nothing to tell any more. */
    Optional<News> news(Follower f) {
        return jdbc.sql(ONE).params(f.report(), f.user()).query((row, n) -> new News(Change.valueOf(row.getString("state")), Report.Type.valueOf(row.getString("type_code")),
            row.getString("areas"), row.getBoolean("sample"), row.getString("language"), row.getString("email"))).optional();
    }

    void told(Follower f, Change change) {
        told.execute(f.user(), f.report(), change.name());
    }

    void failed(Follower f, Change change) {
        failed.execute(f.user(), f.report(), change.name());
    }
}
