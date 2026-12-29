package lk.warnings.admin;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/** Who did what, and when. The API's database account can add lines but never change or delete one. */
@Repository
public class AdminLog {
    /** A new one also needs a migration for the check in the database, and a text in the website's three languages.
     *  From HIDDEN_FAKE on they are only in old lines. */
    public enum Action { ACCOUNT_MADE, PASSWORD_SET, SIGNED_IN, SIGNED_OUT, HIDDEN, BLOCKED, UNBLOCKED, COMMENT_DELETED,
        HIDDEN_FAKE, HIDDEN_MISTAKE, FAKE_CORRECTED, PUSH_APPROVED }

    /** {@code about}: the number of the warning, of the account for BLOCKED and UNBLOCKED, or of the comment. Empty for the others. */
    record LogEntry(long id, String who, Action action, Long about, OffsetDateTime doneAt) {}

    record LogPage(List<LogEntry> entries, boolean more) {}

    static final int PAGE = 50;
    /** Takes one page and one line more first, then looks up who. Joining first made Oracle read the whole log. */
    private static final String PAGE_QUERY = """
        SELECT l.id, u.email AS who, l.action, l.about, l.done_at
        FROM (SELECT id, admin_id, action, about, done_at FROM admin_log WHERE id < ? ORDER BY id DESC FETCH FIRST 51 ROWS ONLY) l
        JOIN app_user u ON u.id = l.admin_id ORDER BY l.id DESC""";

    private final JdbcClient jdbc;

    AdminLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Only inside the transaction of the change itself, so that neither is ever saved without the other. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(long adminId, Action action) {
        jdbc.sql("INSERT INTO admin_log (admin_id, action) VALUES (?, ?)").params(adminId, action.name()).update();
    }

    /** The same, with the number of what it was done to. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(long adminId, Action action, long about) {
        jdbc.sql("INSERT INTO admin_log (admin_id, action, about) VALUES (?, ?, ?)").params(adminId, action.name(), about).update();
    }

    /** The newest lines with a number below {@code before}. */
    LogPage page(long before) {
        List<LogEntry> found = jdbc.sql(PAGE_QUERY).param(before).query(LogEntry.class).list();
        return new LogPage(found.stream().limit(PAGE).toList(), found.size() > PAGE);
    }
}
