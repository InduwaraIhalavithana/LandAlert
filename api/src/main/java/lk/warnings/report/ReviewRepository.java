package lk.warnings.report;

import org.springframework.jdbc.core.SqlOutParameter;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.SimpleJdbcCall;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

import static lk.warnings.report.ReportRepository.in;
import static lk.warnings.report.ReportRepository.rule;
import static lk.warnings.report.ReportRepository.time;

/** What only the admin sees of the reports, and what only the admin does with them. */
@Repository
class ReviewRepository {
    /**
     * {@code account}: the number of who posted it, empty once the account is gone, and {@code strikes} how many that person has.
     * {@code flags} can be 0 although it was flagged, when those accounts are gone.
     */
    record Review(long id, Report.Type type, double latitude, double longitude, List<String> areas, int confirmations, int notTrue, int flags,
                  Instant postedAt, Instant endsAt, Instant flaggedAt, Instant disputedAt, Instant hiddenAt, Report.HiddenReason hiddenReason,
                  Long account, int strikes, boolean sample) {}

    /** A report the admin has not been told about. */
    record News(long id, boolean flagged, boolean disputed) {}

    /** SAME and OTHER: it was hidden before, for the same or for the other reason. */
    enum Hidden { HIDDEN, SAME, OTHER, NONE }

    /** SAME: it was hidden as a mistake already. NONE: not hidden, or gone. */
    enum Corrected { CORRECTED, SAME, NONE }

    /** SAME: the admin sent it before. NO: it is confirmed, disputed, cleared or a sample. NONE: ended, hidden or gone. */
    enum Approved { APPROVED, SAME, NO, NONE }

    /** Whether people were told about a warning, or the admin may do that now. */
    enum AlertState { SENT, POSSIBLE, NOT_POSSIBLE }

    static final int PAGE = 50;
    private static final String COLUMNS = """
        SELECT r.*, (SELECT LISTAGG(a.division_code, ',') WITHIN GROUP (ORDER BY a.division_code) FROM report_area a WHERE a.report_id = r.id) AS areas,
          (SELECT COUNT(*) FROM report_vote v WHERE v.report_id = r.id AND v.vote = 'NOT_TRUE' AND v.counts = 1) AS not_true,
          (SELECT COUNT(*) FROM report_flag f WHERE f.report_id = r.id) AS flags,
          (SELECT COUNT(*) FROM strike s WHERE s.user_id = r.user_id) AS strikes
        FROM report r JOIN""";
    /** The words of the two indexes in V10. Empty for the reports that do not belong in the list. */
    private static final String OPEN_ID = "CASE WHEN hidden_at IS NULL AND (flagged_at IS NOT NULL OR disputed_at IS NOT NULL) THEN id END",
        HIDDEN_ID = "CASE WHEN hidden_at IS NOT NULL THEN id END";
    private static final String OPEN = COLUMNS + " (SELECT " + OPEN_ID + " AS n FROM report WHERE " + OPEN_ID + " < ? ORDER BY " + OPEN_ID
        + " DESC FETCH FIRST 51 ROWS ONLY) page ON page.n = r.id ORDER BY r.id DESC";
    private static final String HIDDEN = COLUMNS + " (SELECT " + HIDDEN_ID + " AS n FROM report WHERE " + HIDDEN_ID + " < ? ORDER BY " + HIDDEN_ID
        + " DESC FETCH FIRST 51 ROWS ONLY) page ON page.n = r.id ORDER BY r.id DESC";

    private final JdbcClient jdbc;
    private final SimpleJdbcCall hide, correct, approve, unblock, told;

    ReviewRepository(JdbcClient jdbc, DataSource database) {
        this.jdbc = jdbc;
        hide = rule(database, "hide", in("p_id", Types.NUMERIC), in("p_reason", Types.VARCHAR), new SqlOutParameter("p_result", Types.VARCHAR));
        correct = rule(database, "correct", in("p_id", Types.NUMERIC), new SqlOutParameter("p_result", Types.VARCHAR));
        approve = rule(database, "approve", in("p_id", Types.NUMERIC), new SqlOutParameter("p_result", Types.VARCHAR));
        unblock = rule(database, "unblock", in("p_user", Types.NUMERIC), new SqlOutParameter("p_result", Types.VARCHAR));
        told = rule(database, "told", in("p_ids", Types.VARCHAR));
    }

    /** Flagged or disputed and not hidden, also when it has ended. One more than a page, so the caller knows whether there are more. */
    List<Review> open(long before) {
        return jdbc.sql(OPEN).param(before).query(ReviewRepository::review).list();
    }

    List<Review> hidden(long before) {
        return jdbc.sql(HIDDEN).param(before).query(ReviewRepository::review).list();
    }

    Hidden hide(long id, Report.HiddenReason reason) {
        return Hidden.valueOf((String) hide.execute(id, reason.name()).get("p_result"));
    }

    Corrected correct(long id) {
        return Corrected.valueOf((String) correct.execute(id).get("p_result"));
    }

    Approved approve(long id) {
        return Approved.valueOf((String) approve.execute(id).get("p_result"));
    }

    AlertState alert(long id) {
        return jdbc.sql("""
            SELECT CASE WHEN EXISTS (SELECT 1 FROM alert a WHERE a.report_id = r.id AND a.kind = 'WARNING') THEN 'SENT'
              WHEN r.sample = 0 AND r.confirmed_at IS NULL AND r.disputed_at IS NULL AND r.cleared_at IS NULL AND r.hidden_at IS NULL AND r.ends_at > SYSTIMESTAMP
              THEN 'POSSIBLE' ELSE 'NOT_POSSIBLE' END FROM report r WHERE r.id = ?""").param(id).query(AlertState.class).optional().orElse(AlertState.NOT_POSSIBLE);
    }

    /** False when this person is not blocked. */
    boolean unblock(long account) {
        return "UNBLOCKED".equals(unblock.execute(account).get("p_result"));
    }

    List<News> news() {
        return jdbc.sql("SELECT id, NVL2(flagged_at, 1, 0) AS flagged, NVL2(disputed_at, 1, 0) AS disputed FROM report WHERE admin_told_at IS NULL AND "
                + OPEN_ID + " > 0 ORDER BY " + OPEN_ID + " FETCH FIRST 200 ROWS ONLY")
            .query((row, n) -> new News(row.getLong("id"), row.getBoolean("flagged"), row.getBoolean("disputed"))).list();
    }

    void told(List<News> news) {
        told.execute(news.stream().map(n -> String.valueOf(n.id())).collect(Collectors.joining(",")));
    }

    private static Review review(ResultSet row, int number) throws SQLException {
        String reason = row.getString("hidden_reason");
        return new Review(row.getLong("id"), Report.Type.valueOf(row.getString("type_code")), row.getDouble("latitude"), row.getDouble("longitude"),
            List.of(row.getString("areas").split(",")), row.getInt("confirmations"), row.getInt("not_true"), row.getInt("flags"),
            time(row, "posted_at"), time(row, "ends_at"), time(row, "flagged_at"), time(row, "disputed_at"), time(row, "hidden_at"),
            reason == null ? null : Report.HiddenReason.valueOf(reason), row.getObject("user_id", Long.class), row.getInt("strikes"),
            row.getBoolean("sample"));
    }
}
