package lk.warnings.report;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

/** Reads the strikes. report_rules gives them, takes them away and decides when there are too many. */
@Repository
class Strikes {
    /** One report of this person that was hidden as fake: which type, when it was posted and when it was hidden. */
    record Strike(Report.Type type, Instant postedAt, Instant givenAt) {}

    /** {@code blocked}: may not post or vote. */
    record Standing(boolean blocked, List<Strike> strikes) {}

    /** {@code account} is only a number: the admin is never shown an email address. */
    record Blocked(long account, int strikes, OffsetDateTime since) {}

    private final JdbcClient jdbc;

    Strikes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Standing of(long user) {
        List<Strike> all = jdbc.sql("SELECT type_code, posted_at, given_at FROM strike WHERE user_id = ? ORDER BY id DESC").param(user)
            .query((row, n) -> new Strike(Report.Type.valueOf(row.getString("type_code")), ReportRepository.time(row, "posted_at"),
                ReportRepository.time(row, "given_at"))).list();
        return new Standing(jdbc.sql("SELECT report_rules.blocked(?) FROM dual").param(user).query(Integer.class).single() == 1, all);
    }

    /** Newest first. */
    List<Blocked> blocked() {
        return jdbc.sql("""
            SELECT user_id AS account, COUNT(*) AS strikes, MAX(given_at) AS since FROM strike
            GROUP BY user_id HAVING report_rules.blocked(user_id) = 1 ORDER BY since DESC, account FETCH FIRST 200 ROWS ONLY""").query(Blocked.class).list();
    }
}
