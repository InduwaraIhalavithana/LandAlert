package lk.warnings.report;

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
import java.util.stream.Collectors;

/** Reads the reports. Every change is made by the database package report_rules (R__report_rules.sql). */
@Repository
class ReportRepository {
    /** One of the three: the new report, the ones it could be, or neither when the account is gone. */
    record Posted(Long id, List<Long> near) {}

    enum Withdrawn { DELETED, CONFIRMED, NONE }

    /** Confirmed ones first, then the newest. */
    private static final String ACTIVE = """
        SELECT r.id, r.type_code, r.latitude, r.longitude, r.confirmations, r.confirmed_at, r.posted_at, r.last_confirmed_at, r.ends_at,
          (SELECT LISTAGG(a.division_code, ',') WITHIN GROUP (ORDER BY a.division_code) FROM report_area a WHERE a.report_id = r.id) AS areas
        FROM report r WHERE r.ends_at > SYSTIMESTAMP
        ORDER BY CASE WHEN r.confirmed_at IS NULL THEN 1 ELSE 0 END, r.posted_at DESC, r.id DESC""";

    private final JdbcClient jdbc;
    private final SimpleJdbcCall post, withdraw, forget, removeOld;

    ReportRepository(JdbcClient jdbc, DataSource database) {
        this.jdbc = jdbc;
        post = rule(database, "post", in("p_user", Types.NUMERIC), in("p_type", Types.VARCHAR), in("p_latitude", Types.NUMERIC),
            in("p_longitude", Types.NUMERIC), in("p_areas", Types.VARCHAR), in("p_different", Types.VARCHAR),
            new SqlOutParameter("p_id", Types.NUMERIC), new SqlOutParameter("p_near", Types.VARCHAR));
        withdraw = rule(database, "withdraw", in("p_user", Types.NUMERIC), in("p_id", Types.NUMERIC), new SqlOutParameter("p_result", Types.VARCHAR));
        forget = rule(database, "forget", in("p_user", Types.NUMERIC));
        removeOld = rule(database, "remove_old");
    }

    List<Report> active() {
        return jdbc.sql(ACTIVE).query(ReportRepository::report).list();
    }

    /** The active reports this person posted. */
    List<Long> of(long user) {
        return jdbc.sql("SELECT id FROM report WHERE user_id = ? AND ends_at > SYSTIMESTAMP ORDER BY id DESC").param(user).query(Long.class).list();
    }

    Posted post(long user, Report.Type type, BigDecimal latitude, BigDecimal longitude, List<String> areas, List<Long> different) {
        Map<String, Object> out = post.execute(user, type.name(), latitude, longitude, String.join(",", areas),
            different.stream().map(String::valueOf).collect(Collectors.joining(",")));
        String near = (String) out.get("p_near");
        return new Posted(out.get("p_id") instanceof Number id ? id.longValue() : null,
            near == null ? List.of() : Arrays.stream(near.split(",")).map(Long::valueOf).toList());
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

    private static SimpleJdbcCall rule(DataSource database, String name, SqlParameter... parameters) {
        return new SimpleJdbcCall(database).withCatalogName("report_rules").withProcedureName(name)
            .withoutProcedureColumnMetaDataAccess().declareParameters(parameters);
    }

    private static SqlParameter in(String name, int type) {
        return new SqlParameter(name, type);
    }

    private static Report report(ResultSet row, int number) throws SQLException {
        return new Report(row.getLong("id"), Report.Type.valueOf(row.getString("type_code")), row.getDouble("latitude"), row.getDouble("longitude"),
            List.of(row.getString("areas").split(",")), time(row, "confirmed_at") == null ? Report.State.NEW : Report.State.CONFIRMED,
            row.getInt("confirmations"), time(row, "posted_at"), time(row, "last_confirmed_at"), time(row, "ends_at"));
    }

    private static Instant time(ResultSet row, String column) throws SQLException {
        OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
        return time == null ? null : time.toInstant();
    }
}
