package lk.warnings.alert;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** Who gets which alert, and what became of each message. The times are the database's, so two copies of the API never send the same one. */
@Repository
class AlertRepository {
    enum Kind { WARNING, CLEARED, HIDDEN }

    /** What is needed to send one message. {@code approved}: by the admin, and nobody has confirmed it yet. {@code mayHave}: an earlier try may have arrived. {@code life}: seconds in which it is still of use. */
    record Message(long id, long device, String endpoint, String browserKey, String secret, String language, long report, Kind kind, String type,
                   String place, boolean wholeArea, int tries, boolean mayHave, long life, boolean approved) {}

    /** One that never arrived. {@code answer}: what the push service said, empty when it said nothing. */
    record Failed(long id, long report, String type, Kind kind, OffsetDateTime doneAt, int tries, Integer answer) {}

    static final int PAGE = 50;

    /** The warning that an alert is about. */
    private record About(long id, String type, BigDecimal latitude, BigDecimal longitude, long poster) {}

    /** How long "cleared" and corrections are tried: the warning itself has ended by then. */
    private static final String FOLLOW_UP = "INTERVAL '6' HOUR";
    /** How long one try may take before another copy of the API may do it again. More than WebPush waits. */
    static final Duration ONE_TRY = Duration.ofSeconds(60);

    /** Looked at again just before each try. A disputed warning is held back: the dispute can end. */
    private static final String SENDABLE = """
        EXISTS (SELECT 1 FROM alert a JOIN report r ON r.id = a.report_id WHERE a.id = m.alert_id AND (
          a.kind = 'WARNING' AND r.hidden_at IS NULL AND r.cleared_at IS NULL AND r.disputed_at IS NULL AND r.ends_at > SYSTIMESTAMP
          OR a.kind = 'CLEARED' AND r.hidden_at IS NULL AND a.made_at > SYSTIMESTAMP - %1$s OR a.kind = 'HIDDEN' AND a.made_at > SYSTIMESTAMP - %1$s))"""
        .formatted(FOLLOW_UP);
    private static final String DUE = " CASE WHEN m.state = 'WAITING' THEN m.next_try_at END <= SYSTIMESTAMP AND (m.busy_until IS NULL OR m.busy_until <= SYSTIMESTAMP) AND " + SENDABLE;

    private static final String MESSAGE = """
        SELECT m.device_id, v.endpoint, v.browser_key, v.secret, v.language, r.id AS report, a.kind, r.type_code, p.name, p.reach_km, m.tries, NVL2(r.approved_at, NVL2(r.confirmed_at, 0, 1), 0) AS approved,
          ROUND((CAST(SYS_EXTRACT_UTC(CASE a.kind WHEN 'WARNING' THEN r.ends_at ELSE a.made_at + %s END) AS DATE) - CAST(SYS_EXTRACT_UTC(SYSTIMESTAMP) AS DATE)) * 86400) AS life
        FROM delivery m JOIN device v ON v.id = m.device_id JOIN alert a ON a.id = m.alert_id JOIN report r ON r.id = a.report_id LEFT JOIN place p ON p.id = m.place_id
        WHERE m.id = ?""".formatted(FOLLOW_UP);
    private static final String GIVE_UP = """
        UPDATE delivery m SET state = CASE WHEN tries > 0 AND may_have = 0 THEN 'FAILED' ELSE 'DROPPED' END, done_at = SYSTIMESTAMP, busy_until = NULL
        WHERE CASE WHEN m.state = 'WAITING' THEN m.next_try_at END IS NOT NULL AND (m.busy_until IS NULL OR m.busy_until <= SYSTIMESTAMP)
          AND EXISTS (SELECT 1 FROM alert a JOIN report r ON r.id = a.report_id WHERE a.id = m.alert_id AND (
            a.kind = 'WARNING' AND (r.hidden_at IS NOT NULL OR r.cleared_at IS NOT NULL OR r.ends_at <= SYSTIMESTAMP)
            OR a.kind = 'CLEARED' AND r.hidden_at IS NOT NULL OR a.kind <> 'WARNING' AND a.made_at <= SYSTIMESTAMP - %s))""".formatted(FOLLOW_UP);

    private final JdbcClient jdbc;

    AlertRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * What nobody has worked out yet. One about a disputed warning waits until the dispute is over. "Cleared" and a correction wait until
     * every message before them is done, so that they also reach whoever gets the first one at this very moment.
     */
    List<Long> open() {
        return jdbc.sql("""
            SELECT /*+ LEADING(a) INDEX(a alert_open_ix) USE_NL(r) INDEX(r report_pk) */ a.id FROM alert a JOIN report r ON r.id = a.report_id WHERE CASE WHEN a.planned_at IS NULL THEN a.id END IS NOT NULL
              AND NOT (a.kind = 'WARNING' AND r.disputed_at IS NOT NULL AND r.cleared_at IS NULL AND r.hidden_at IS NULL AND r.ends_at > SYSTIMESTAMP)
              AND NOT EXISTS (SELECT 1 FROM alert b WHERE b.report_id = a.report_id AND b.id < a.id
                AND (b.planned_at IS NULL OR EXISTS (SELECT 1 FROM delivery d WHERE d.alert_id = b.id AND d.state = 'WAITING')))
            ORDER BY a.id""").query(Long.class).list();
    }

    /** Makes a message for each device that has to get this alert. Gives their number. */
    @Transactional
    public int plan(long alert, String pushKey) {
        Optional<Kind> kind = jdbc.sql("SELECT kind FROM alert WHERE id = ? AND planned_at IS NULL FOR UPDATE SKIP LOCKED").param(alert).query(Kind.class).optional();
        if (kind.isEmpty()) return 0;   // another copy of the API does it
        int made = kind.get() == Kind.WARNING ? first(alert, pushKey) : followUp(alert);
        jdbc.sql("UPDATE alert SET planned_at = SYSTIMESTAMP WHERE id = ?").param(alert).update();
        return made;
    }

    /**
     * Every device of everyone with a place that the warning reaches, by the same distance as on the website. Not the person who posted it or
     * who last said "I see it too": they were there. A person with two such places gets one message per device, with the nearest place in it.
     */
    private int first(long alert, String pushKey) {
        // By itself and first: with these numbers in hand Oracle uses its indexes. In one query it read every place and every vote.
        Optional<About> about = jdbc.sql("""
            SELECT r.id, r.type_code AS type, r.latitude, r.longitude, NVL(r.user_id, 0) AS poster FROM alert a JOIN report r ON r.id = a.report_id
            WHERE a.id = ? AND r.sample = 0 AND r.hidden_at IS NULL AND r.cleared_at IS NULL AND r.ends_at > SYSTIMESTAMP""").param(alert).query(About.class).optional();
        if (about.isEmpty()) return 0;
        About r = about.get();
        return jdbc.sql("""
            INSERT INTO delivery (alert_id, device_id, place_id)
            WITH reached AS (
              SELECT /*+ INDEX(p place_latitude_ix) */ p.id, p.user_id, report_rules.metres(p.latitude, p.longitude, :latitude, :longitude) AS away FROM place p
              WHERE p.latitude BETWEEN :latitude - 0.1 AND :latitude + 0.1 AND p.longitude BETWEEN :longitude - 0.1 AND :longitude + 0.1
                AND report_rules.metres(p.latitude, p.longitude, :latitude, :longitude) <= p.reach_km * 1000
              UNION
              SELECT /*+ LEADING(ra pa p) USE_NL(pa) INDEX(pa place_area_division_ix) USE_NL(p) INDEX(p place_pk) */ p.id, p.user_id, report_rules.metres(p.latitude, p.longitude, :latitude, :longitude)
              FROM report_area ra JOIN place_area pa ON pa.division_code = ra.division_code JOIN place p ON p.id = pa.place_id
              WHERE ra.report_id = :report AND p.reach_km IS NULL)
            SELECT :alert, device_id, place_id FROM (
              SELECT /*+ LEADING(p) USE_NL(d) INDEX(d device_user_ix) */ d.id AS device_id, p.id AS place_id, ROW_NUMBER() OVER (PARTITION BY d.id ORDER BY p.away, p.id) AS nearest
              FROM reached p JOIN device d ON d.user_id = p.user_id
              WHERE d.push_key = :key AND p.user_id <> :poster
                AND NOT EXISTS (SELECT 1 FROM place_type_off o WHERE o.place_id = p.id AND o.type_code = :type)
                AND p.user_id NOT IN (SELECT user_id FROM report_vote WHERE report_id = :report AND vote = 'SEEN' AND user_id IS NOT NULL))
            WHERE nearest = 1""").param("alert", alert).param("report", r.id()).param("type", r.type()).param("latitude", r.latitude()).param("longitude", r.longitude())
            .param("poster", r.poster()).param("key", pushKey).update();
    }

    /** The devices that got the warning, or may have. */
    private int followUp(long alert) {
        return jdbc.sql("""
            INSERT INTO delivery (alert_id, device_id, place_id)
            SELECT a.id, d.device_id, d.place_id FROM alert a JOIN alert w ON w.report_id = a.report_id AND w.kind = 'WARNING' JOIN delivery d ON d.alert_id = w.id
            WHERE a.id = ? AND (d.state = 'SENT' OR d.may_have = 1)""").param(alert).update();
    }

    /** First the ones that were never tried, so that a push service that is down does not hold up the others. */
    List<Long> due(int most) {
        return jdbc.sql("SELECT m.id FROM delivery m WHERE" + DUE + " ORDER BY m.tries, m.id FETCH FIRST ? ROWS ONLY").param(most).query(Long.class).list();
    }

    /** Takes one message to send it now. Empty when that is no longer needed, or when someone else took it. */
    @Transactional
    public Optional<Message> take(long id) {
        Optional<Boolean> mayHave = jdbc.sql("SELECT m.may_have FROM delivery m WHERE m.id = ? AND" + DUE + " FOR UPDATE SKIP LOCKED")
            .param(id).query((row, n) -> row.getBoolean(1)).optional();
        if (mayHave.isEmpty()) return Optional.empty();
        // From here on it may arrive, also when this copy of the API stops before it can say so.
        jdbc.sql("UPDATE delivery SET tries = tries + 1, may_have = 1, busy_until = SYSTIMESTAMP + NUMTODSINTERVAL(?, 'SECOND') WHERE id = ?")
            .params(ONE_TRY.toSeconds(), id).update();
        return jdbc.sql(MESSAGE).param(id).query((row, n) -> new Message(id, row.getLong("device_id"), row.getString("endpoint"),
                row.getString("browser_key"), row.getString("secret"), row.getString("language"), row.getLong("report"), Kind.valueOf(row.getString("kind")),
                row.getString("type_code"), row.getString("name"), row.getString("reach_km") == null, row.getInt("tries"), mayHave.get(), row.getLong("life"), row.getBoolean("approved"))).optional();
    }

    void sent(long id, int answer) {
        jdbc.sql("UPDATE delivery SET state = 'SENT', done_at = SYSTIMESTAMP, busy_until = NULL, answer = ? WHERE id = ? AND state = 'WAITING'").params(answer, id).update();
    }

    /** {@code answer} is null when none came. */
    void failed(long id, Integer answer, boolean mayHave) {
        jdbc.sql("UPDATE delivery SET state = 'FAILED', done_at = SYSTIMESTAMP, busy_until = NULL, answer = ?, may_have = ? WHERE id = ? AND state = 'WAITING'")
            .params(answer, mayHave ? 1 : 0, id).update();
    }

    void again(long id, Integer answer, boolean mayHave, Duration wait) {
        jdbc.sql("""
            UPDATE delivery SET next_try_at = SYSTIMESTAMP + NUMTODSINTERVAL(?, 'SECOND'), busy_until = NULL, answer = ?, may_have = ?
            WHERE id = ? AND state = 'WAITING'""").params(wait.toSeconds(), answer, mayHave ? 1 : 0, id).update();
    }

    /** The push service does not know this browser any more. Its messages go too. Not when it has a new address since. */
    void gone(long device, String endpoint) {
        jdbc.sql("DELETE FROM device WHERE id = ? AND endpoint = ?").params(device, endpoint).update();
    }

    /** One more than a page, so the caller knows whether there are more. */
    List<Failed> failed(long before) {
        return jdbc.sql("""
            SELECT d.id, a.report_id AS report, r.type_code AS type, a.kind, d.done_at, d.tries, d.answer
            FROM (SELECT CASE WHEN state = 'FAILED' THEN id END AS n FROM delivery WHERE CASE WHEN state = 'FAILED' THEN id END < ?
              ORDER BY CASE WHEN state = 'FAILED' THEN id END DESC FETCH FIRST 51 ROWS ONLY) page
            JOIN delivery d ON d.id = page.n JOIN alert a ON a.id = d.alert_id JOIN report r ON r.id = a.report_id ORDER BY d.id DESC""")
            .param(before).query(Failed.class).list();
    }

    /** Gives up what is no longer of use, unless it is being sent right now. One that was tried and never got through is a failure. */
    int giveUp() {
        return jdbc.sql(GIVE_UP).update();
    }
}
