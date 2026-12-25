package lk.warnings.report;

import lk.warnings.report.ReportService.Spot;
import org.springframework.jdbc.core.SqlOutParameter;
import org.springframework.jdbc.core.SqlParameter;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.SimpleJdbcCall;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Reads the reports. Every change is made by the database package report_rules (R__report_rules.sql). */
@Repository
class ReportRepository {
    /** The new report, or the ones it could be, or blocked, or none of these when the account is gone. */
    record Posted(Long id, List<Long> near, boolean blocked) {}

    enum Withdrawn { DELETED, CONFIRMED, NONE }

    /** SAVED: kept, but it does not count, because the account was new. GONE: the account, not the report. */
    enum Voted { COUNTED, SAVED, OWN, CLEARED, BLOCKED, NONE, GONE }

    enum Flagged { FLAGGED, OWN, NONE, GONE }

    record MyVote(long report, Report.Vote vote, boolean counts) {}

    /** Confirmed ones first, then the newest. The state is the first that fits. */
    private static final String ACTIVE = """
        SELECT r.id, r.type_code, r.latitude, r.longitude, r.confirmations, r.posted_at, r.last_confirmed_at, r.ends_at, r.sample,
          CASE WHEN r.cleared_at IS NOT NULL THEN 'CLEARED' WHEN r.disputed_at IS NOT NULL THEN 'DISPUTED'
            WHEN r.confirmed_at IS NOT NULL THEN 'CONFIRMED' ELSE 'NEW' END AS state,
          (SELECT LISTAGG(a.division_code, ',') WITHIN GROUP (ORDER BY a.division_code) FROM report_area a WHERE a.report_id = r.id) AS areas
        FROM report r WHERE r.ends_at > SYSTIMESTAMP
        ORDER BY CASE state WHEN 'CONFIRMED' THEN 0 ELSE 1 END, r.posted_at DESC, r.id DESC""";

    private final JdbcClient jdbc;
    private final SimpleJdbcCall post, vote, withdraw, flag, forget, removeOld;

    ReportRepository(JdbcClient jdbc, DataSource database) {
        this.jdbc = jdbc;
        post = rule(database, "post", in("p_user", Types.NUMERIC), in("p_type", Types.VARCHAR), in("p_latitude", Types.NUMERIC),
            in("p_longitude", Types.NUMERIC), in("p_areas", Types.VARCHAR), in("p_different", Types.VARCHAR),
            new SqlOutParameter("p_id", Types.NUMERIC), new SqlOutParameter("p_near", Types.VARCHAR),
            new SqlOutParameter("p_blocked", Types.NUMERIC));
        vote = rule(database, "vote", in("p_user", Types.NUMERIC), in("p_id", Types.NUMERIC), in("p_vote", Types.VARCHAR), new SqlOutParameter("p_result", Types.VARCHAR));
        withdraw = rule(database, "withdraw", in("p_user", Types.NUMERIC), in("p_id", Types.NUMERIC), new SqlOutParameter("p_result", Types.VARCHAR));
        flag = rule(database, "flag", in("p_user", Types.NUMERIC), in("p_id", Types.NUMERIC), new SqlOutParameter("p_result", Types.VARCHAR));
        forget = rule(database, "forget", in("p_user", Types.NUMERIC));
        removeOld = rule(database, "remove_old");
    }

    List<Report> active() {
        return jdbc.sql(ACTIVE).withFetchSize(500).query(ReportRepository::report).list();
    }

    /** The active reports this person posted. */
    List<Long> of(long user) {
        return jdbc.sql("SELECT id FROM report WHERE user_id = ? AND ends_at > SYSTIMESTAMP ORDER BY id DESC").param(user).query(Long.class).list();
    }

    /** The hint: start from this person's few votes. Oracle would rather go through all active reports first. */
    List<MyVote> votesOf(long user) {
        return jdbc.sql("""
            SELECT /*+ LEADING(v) USE_NL(r) INDEX(r report_pk) */ v.report_id AS report, v.vote, v.counts FROM report_vote v JOIN report r ON r.id = v.report_id
            WHERE v.user_id = ? AND r.ends_at > SYSTIMESTAMP ORDER BY v.report_id DESC""").param(user)
            .query((row, n) -> new MyVote(row.getLong("report"), Report.Vote.valueOf(row.getString("vote")), row.getBoolean("counts"))).list();
    }

    /** Where an active report is. */
    Optional<Spot> spot(long id) {
        return jdbc.sql("SELECT latitude, longitude FROM report WHERE id = ? AND ends_at > SYSTIMESTAMP").param(id)
            .query((row, n) -> new Spot(row.getDouble("latitude"), row.getDouble("longitude"))).optional();
    }

    Voted vote(long user, long id, Report.Vote choice) {
        String result = (String) vote.execute(user, id, choice.name()).get("p_result");
        return result == null ? Voted.GONE : Voted.valueOf(result);
    }

    Posted post(long user, Report.Type type, BigDecimal latitude, BigDecimal longitude, List<String> areas, List<Long> different) {
        Map<String, Object> out = post.execute(user, type.name(), latitude, longitude, String.join(",", areas),
            different.stream().map(String::valueOf).collect(Collectors.joining(",")));
        String near = (String) out.get("p_near");
        return new Posted(out.get("p_id") instanceof Number id ? id.longValue() : null,
            near == null ? List.of() : Arrays.stream(near.split(",")).map(Long::valueOf).toList(),
            out.get("p_blocked") instanceof Number blocked && blocked.intValue() == 1);
    }

    Flagged flag(long user, long id) {
        String result = (String) flag.execute(user, id).get("p_result");
        return result == null ? Flagged.GONE : Flagged.valueOf(result);
    }

    /** The active reports this person flagged. */
    List<Long> flagsOf(long user) {
        return jdbc.sql("SELECT /*+ LEADING(f) USE_NL(r) INDEX(r report_pk) */ f.report_id FROM report_flag f JOIN report r ON r.id = f.report_id WHERE f.user_id = ? AND r.ends_at > SYSTIMESTAMP ORDER BY f.report_id DESC")
            .param(user).query(Long.class).list();
    }

    Withdrawn withdraw(long user, long id) {
        return Withdrawn.valueOf((String) withdraw.execute(user, id).get("p_result"));
    }

    void forget(long user) {
        forget.execute(user);
    }

    void removeOld() {
        removeOld.execute();
    }

    static SimpleJdbcCall rule(DataSource database, String name, SqlParameter... parameters) {
        return new SimpleJdbcCall(database).withCatalogName("report_rules").withProcedureName(name)
            .withoutProcedureColumnMetaDataAccess().declareParameters(parameters);
    }

    static SqlParameter in(String name, int type) {
        return new SqlParameter(name, type);
    }

    private static Report report(ResultSet row, int number) throws SQLException {
        return new Report(row.getLong("id"), Report.Type.valueOf(row.getString("type_code")), row.getDouble("latitude"), row.getDouble("longitude"),
            List.of(row.getString("areas").split(",")), Report.State.valueOf(row.getString("state")),
            row.getInt("confirmations"), time(row, "posted_at"), time(row, "last_confirmed_at"), time(row, "ends_at"),
            row.getBoolean("sample"));
    }

    static Instant time(ResultSet row, String column) throws SQLException {
        OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
        return time == null ? null : time.toInstant();
    }
}
