package lk.warnings.report;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import lk.warnings.division.AreaFinder;
import lk.warnings.report.CommentRepository.Said;
import lk.warnings.report.ReportRepository.Flagged;
import lk.warnings.report.ReportRepository.Posted;
import lk.warnings.report.ReportRepository.Voted;
import lk.warnings.report.ReportService.Spot;
import lk.warnings.report.ReviewRepository.Banned;
import lk.warnings.report.ReviewRepository.Hidden;
import lk.warnings.report.SampleWorld.Event;
import lk.warnings.report.SampleWorld.Person;
import lk.warnings.report.SampleWorld.Story;
import lk.warnings.report.SampleWorld.What;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;

/**
 * Loads the made-up people and warnings, or takes them away. A program of its own (load-sample-data.bat), not a part of the running site:
 * it signs in as the owner of the tables, because it moves times into the past, and the site itself must never be able to do that.
 */
public final class SampleData {
    /** What the person who started it should read. */
    static final class Stop extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Stop(String message) {
            super(message);
        }
    }

    record Loaded(int people, int warnings, int active) {}

    private final JdbcClient jdbc;
    private final ReportRepository reports;
    private final ReviewRepository reviews;
    private final CommentRepository comments;
    private final AreaFinder areas;
    private final String admin;

    /** {@code database}: signed in as the owner of the tables. */
    SampleData(javax.sql.DataSource database, AreaFinder areas, String admin) {
        this.jdbc = JdbcClient.create(database);
        this.reports = new ReportRepository(jdbc, database);
        this.reviews = new ReviewRepository(jdbc, database);
        this.comments = new CommentRepository(jdbc, database);
        this.areas = areas;
        this.admin = admin.strip().toLowerCase(Locale.ROOT);
    }

    public static void main(String[] args) throws Exception {
        // Without Spring Boot the log would show every query with its values.
        ((Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)).setLevel(Level.WARN);
        String what = args.length == 1 ? args[0] : "";
        var database = database(setting("DB_URL"), setting("APP_USER_PASSWORD"));
        try {
            var transaction = new TransactionTemplate(new DataSourceTransactionManager(database));
            SampleData data = new SampleData(database, new AreaFinder(), setting("ADMIN_EMAIL"));
            // All or nothing: when it stops halfway, the samples from before are still there.
            switch (what) {
                case "load" -> {
                    String password = setting("SAMPLE_PASSWORD");
                    Loaded l = Objects.requireNonNull(transaction.execute(t -> data.load(password)));
                    System.out.printf("Loaded %d people and %d warnings, %d of them on the map now.%n", l.people(), l.warnings(), l.active());
                    System.out.printf("Sign in as %s with the SAMPLE_PASSWORD from .env.%n", SampleWorld.MAIN);
                }
                case "remove" -> {
                    transaction.executeWithoutResult(t -> data.remove());
                    System.out.println("The sample data is gone.");
                }
                default -> throw new Stop("Say what to do: load or remove.");
            }
        } catch (Stop e) {
            System.out.println("Nothing was changed. " + e.getMessage());
            System.exit(1);
        } catch (DataAccessException e) {
            System.out.println("Nothing was changed. The database refused it. Start the site once with this version, then try again. "
                + e.getMostSpecificCause().getMessage());
            System.exit(1);
        } finally {
            database.destroy();
        }
    }

    /** One connection, as the owner of the tables. It keeps its queries prepared: there are thousands of them, and visitors who vote wait meanwhile. */
    static SingleConnectionDataSource database(String url, String password) {
        var database = new SingleConnectionDataSource(url, "warnings", password, true);
        var settings = new Properties();
        settings.setProperty("oracle.jdbc.implicitStatementCacheSize", "50");
        database.setConnectionProperties(settings);
        return database;
    }

    private static String setting(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new Stop(name + " is missing.");
        return value;
    }

    /** Inside the caller's transaction. Puts new ones in place of the old, with times counted back from now. */
    Loaded load(String password) {
        if (password.length() < 10 || password.getBytes(StandardCharsets.UTF_8).length > 72) throw new Stop("SAMPLE_PASSWORD needs 10 to 72 characters.");
        SampleWorld world = new SampleWorld(areas);
        String hash = PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(password);
        // From here on nobody can sign up, vote or post until it is all there. Reading goes on.
        lock();
        int real = jdbc.sql("SELECT COUNT(*) FROM app_user WHERE sample = 0 AND email <> ?").param(admin).query(Integer.class).single();
        if (real > 0) throw new Stop("This database has " + real + " real account(s), so no sample data goes in.");
        remove();

        Map<Person, Long> ids = new HashMap<>();
        for (Person p : world.people) ids.put(p, add(p, hash));
        for (Story s : world.stories) play(s, ids);
        for (Person p : world.people) if (p.email().equals(SampleWorld.BLOCKED)) block(ids.get(p));
        // Otherwise every loading would mail the admin about all of them.
        jdbc.sql("UPDATE report SET admin_told_at = SYSTIMESTAMP WHERE sample = 1 AND (flagged_at IS NOT NULL OR disputed_at IS NOT NULL)").update();
        jdbc.sql("UPDATE report_comment SET admin_told_at = SYSTIMESTAMP WHERE flagged_at IS NOT NULL AND report_id IN (SELECT id FROM report WHERE sample = 1)").update();
        int active = jdbc.sql("SELECT COUNT(*) FROM report WHERE sample = 1 AND ends_at > SYSTIMESTAMP").query(Integer.class).single();
        return new Loaded(ids.size(), world.stories.size(), active);
    }

    /** Only what is marked as a sample. Also possible when there are real accounts. */
    void remove() {
        lock();
        jdbc.sql("DELETE FROM spring_session WHERE principal_name IN (SELECT TO_CHAR(id) FROM app_user WHERE sample = 1)").update();
        jdbc.sql("DELETE FROM report WHERE sample = 1").update();
        jdbc.sql("DELETE FROM app_user WHERE sample = 1").update();
    }

    private void lock() {
        jdbc.sql("LOCK TABLE app_user IN EXCLUSIVE MODE WAIT 10").update();
    }

    private long add(Person p, String hash) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO app_user (email, password_hash, created_at, sample) VALUES (?, ?, SYSTIMESTAMP - NUMTODSINTERVAL(?, 'HOUR'), 1)")
            .params(p.email(), hash, p.hoursOld()).update(key, "id");
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    /** Everything happens now, through the same rules as on the site, and after each step the warning is made older. */
    private void play(Story s, Map<Person, Long> ids) {
        long id = post(s, ids.get(s.poster()));
        int minute = 0;
        Set<What> done = EnumSet.noneOf(What.class);
        for (Event e : s.events()) {
            pass(id, e.minute() - minute, done);
            minute = e.minute();
            boolean right = switch (e.what()) {
                case SEEN, NOT_TRUE, CLEARED -> reports.vote(ids.get(e.who()), id, Report.Vote.valueOf(e.what().name())) == Voted.COUNTED;
                case FLAG -> reports.flag(ids.get(e.who()), id) == Flagged.FLAGGED;
                case COMMENT -> comments.say(ids.get(e.who()), id, e.text()).result() == Said.SAID;
                case FLAG_COMMENT -> comments.flag(ids.get(e.who()), jdbc.sql("SELECT MAX(id) FROM report_comment WHERE report_id = ?").param(id).query(Long.class).single()) == Flagged.FLAGGED;
                case HIDE -> reviews.hide(id) == Hidden.HIDDEN;
            };
            if (!right) throw new Stop("The rules refused a part of the sample data: " + e.what() + " on a " + s.type() + ".");
            done.add(e.what());
        }
        pass(id, s.age() - minute, done);
    }

    /** The admin did it together with the last hiding. */
    private void block(long person) {
        if (reviews.block(person) != Banned.BLOCKED) throw new Stop("The rules refused to block a sample person.");
        jdbc.sql("UPDATE app_user u SET blocked_at = (SELECT MAX(r.hidden_at) FROM report r WHERE r.user_id = u.id) WHERE id = ?").param(person).update();
    }

    private long post(Story s, long poster) {
        Spot spot = s.spot();
        List<String> found = areas.at(spot.latitude(), spot.longitude());
        BigDecimal latitude = rounded(spot.latitude()), longitude = rounded(spot.longitude());
        Posted p = reports.post(poster, s.type(), latitude, longitude, found, List.of());
        // Not a sample: those never stand so close. Say that it is something else, as a person would.
        if (!p.near().isEmpty()) p = reports.post(poster, s.type(), latitude, longitude, found, p.near());
        if (p.id() == null) throw new Stop("The rules refused a sample warning.");
        return p.id();
    }

    private void pass(long id, int minutes, Set<What> done) {
        jdbc.sql("""
            UPDATE report SET posted_at = posted_at - NUMTODSINTERVAL(:m, 'MINUTE'), ends_at = ends_at - NUMTODSINTERVAL(:m, 'MINUTE'),
              last_confirmed_at = last_confirmed_at - NUMTODSINTERVAL(:m, 'MINUTE'), confirmed_at = confirmed_at - NUMTODSINTERVAL(:m, 'MINUTE'),
              disputed_at = disputed_at - NUMTODSINTERVAL(:m, 'MINUTE'), cleared_at = cleared_at - NUMTODSINTERVAL(:m, 'MINUTE'),
              flagged_at = flagged_at - NUMTODSINTERVAL(:m, 'MINUTE'), hidden_at = hidden_at - NUMTODSINTERVAL(:m, 'MINUTE') WHERE id = :id""")
            .param("m", minutes).param("id", id).update();
        if (done.contains(What.FLAG)) jdbc.sql("UPDATE report_flag SET flagged_at = flagged_at - NUMTODSINTERVAL(:m, 'MINUTE') WHERE report_id = :id").param("m", minutes).param("id", id).update();
        if (done.contains(What.COMMENT)) jdbc.sql("""
            UPDATE report_comment SET posted_at = posted_at - NUMTODSINTERVAL(:m, 'MINUTE'), flagged_at = flagged_at - NUMTODSINTERVAL(:m, 'MINUTE')
            WHERE report_id = :id""").param("m", minutes).param("id", id).update();
    }

    private static BigDecimal rounded(double degrees) {
        return BigDecimal.valueOf(degrees).setScale(4, RoundingMode.HALF_UP);
    }
}
