package lk.warnings.report;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.jdbc.core.SqlOutParameter;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.SimpleJdbcCall;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static lk.warnings.report.ReportRepository.in;
import static lk.warnings.report.ReportRepository.rule;
import static lk.warnings.report.ReportRepository.time;

/** Reads the comments. Every change is made by the database package report_rules (R__report_rules.sql). */
@Repository
class CommentRepository {
    /**
     * As anyone may see it. Never who wrote it: {@code member} is a number that one person has on this warning only, and it is missing
     * when the person who posted the warning wrote it.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Comment(long id, String text, Instant postedAt, Integer member) {}

    /** As the admin sees one that was reported. {@code account}: the number of who wrote it. {@code flags} can be 0 when those accounts are gone. */
    record FlaggedComment(long id, long report, Report.Type type, String text, Instant postedAt, int flags, long account, boolean blocked) {}

    /** {@code id} is empty unless it is SAID or SAME. */
    record Saying(Said result, Long id) {}

    /** SAME: it was saved a moment ago already. GONE: the account, not the report. */
    enum Said { SAID, SAME, CLEARED, BLOCKED, NONE, GONE }

    static final int PAGE = 20, ADMIN_PAGE = 50;
    /** A hidden report ends at that moment, so this leaves its comments out too. */
    private static final String OF_REPORT = """
        SELECT c.id, c.text, c.posted_at, c.member_no
        FROM report r JOIN report_comment c ON c.report_id = r.id
        WHERE r.id = ? AND r.ends_at > SYSTIMESTAMP AND c.id < ? ORDER BY c.id DESC FETCH FIRST 21 ROWS ONLY""";
    /** The words of the index in V17. */
    private static final String FLAGGED_ID = "CASE WHEN flagged_at IS NOT NULL THEN id END";
    private static final String FLAGGED = """
        SELECT c.id, c.report_id, r.type_code, c.text, c.posted_at, c.user_id, (SELECT COUNT(*) FROM comment_flag f WHERE f.comment_id = c.id) AS flags,
          (SELECT COUNT(u.blocked_at) FROM app_user u WHERE u.id = c.user_id) AS blocked
        FROM report_comment c JOIN report r ON r.id = c.report_id JOIN (SELECT\s""" + FLAGGED_ID + " AS n FROM report_comment WHERE " + FLAGGED_ID
        + " < ? ORDER BY " + FLAGGED_ID + " DESC FETCH FIRST 51 ROWS ONLY) page ON page.n = c.id ORDER BY c.id DESC";

    private final JdbcClient jdbc;
    private final SimpleJdbcCall say, unsay, flag, delete, told;

    CommentRepository(JdbcClient jdbc, DataSource database) {
        this.jdbc = jdbc;
        say = rule(database, "say", in("p_user", Types.NUMERIC), in("p_report", Types.NUMERIC), in("p_text", Types.VARCHAR),
            new SqlOutParameter("p_id", Types.NUMERIC), new SqlOutParameter("p_result", Types.VARCHAR));
        unsay = rule(database, "unsay", in("p_user", Types.NUMERIC), in("p_id", Types.NUMERIC), new SqlOutParameter("p_result", Types.VARCHAR));
        flag = rule(database, "flag_comment", in("p_user", Types.NUMERIC), in("p_id", Types.NUMERIC), new SqlOutParameter("p_result", Types.VARCHAR));
        delete = rule(database, "delete_comment", in("p_id", Types.NUMERIC), new SqlOutParameter("p_result", Types.VARCHAR));
        told = rule(database, "told_comments", in("p_ids", Types.VARCHAR));
    }

    /** Of an active report, newest first. One more than a page, so the caller knows whether there are more. */
    List<Comment> of(long report, long before) {
        return jdbc.sql(OF_REPORT).params(report, before)
            .query((row, n) -> new Comment(row.getLong("id"), row.getString("text"), time(row, "posted_at"), row.getObject("member_no", Integer.class))).list();
    }

    /** The comments on this report that this person wrote. */
    List<Long> by(long user, long report) {
        return jdbc.sql("SELECT id FROM report_comment WHERE report_id = ? AND user_id = ? ORDER BY id DESC").params(report, user).query(Long.class).list();
    }

    /** The comments on this report that this person reported. */
    List<Long> flaggedBy(long user, long report) {
        return jdbc.sql("SELECT c.id FROM report_comment c JOIN comment_flag f ON f.comment_id = c.id WHERE c.report_id = ? AND f.user_id = ? ORDER BY c.id DESC")
            .params(report, user).query(Long.class).list();
    }

    Saying say(long user, long report, String text) {
        Map<String, Object> out = say.execute(user, report, text);
        String result = (String) out.get("p_result");
        return new Saying(result == null ? Said.GONE : Said.valueOf(result), out.get("p_id") instanceof Number id ? id.longValue() : null);
    }

    /** False when it is gone or somebody else's. */
    boolean unsay(long user, long id) {
        return "DELETED".equals(unsay.execute(user, id).get("p_result"));
    }

    ReportRepository.Flagged flag(long user, long id) {
        String result = (String) flag.execute(user, id).get("p_result");
        return result == null ? ReportRepository.Flagged.GONE : ReportRepository.Flagged.valueOf(result);
    }

    /** By the admin. False when it is gone. */
    boolean delete(long id) {
        return "DELETED".equals(delete.execute(id).get("p_result"));
    }

    /** The reported ones, newest first, also when their report has ended. One more than a page. */
    List<FlaggedComment> flagged(long before) {
        return jdbc.sql(FLAGGED).param(before).query((row, n) -> new FlaggedComment(row.getLong("id"), row.getLong("report_id"), Report.Type.valueOf(row.getString("type_code")),
            row.getString("text"), time(row, "posted_at"), row.getInt("flags"), row.getLong("user_id"), row.getBoolean("blocked"))).list();
    }

    /** Reported ones the admin has not been told about. */
    List<Long> news() {
        return jdbc.sql("SELECT id FROM report_comment WHERE admin_told_at IS NULL AND " + FLAGGED_ID + " > 0 ORDER BY " + FLAGGED_ID + " FETCH FIRST 200 ROWS ONLY")
            .query(Long.class).list();
    }

    /** So many reported ones there are now. */
    int waiting() {
        return jdbc.sql("SELECT COUNT(*) FROM report_comment WHERE " + FLAGGED_ID + " > 0").query(Integer.class).single();
    }

    void told(List<Long> comments) {
        told.execute(comments.stream().map(String::valueOf).collect(Collectors.joining(",")));
    }
}
