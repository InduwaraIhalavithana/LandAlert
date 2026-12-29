package lk.warnings.report;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/** Reads who may not post or vote. The admin decides that, and report_rules sets it and checks it again at each post and vote. */
@Repository
class Blocks {
    /** {@code account} is only a number: the admin is never shown an email address. */
    record Blocked(long account, OffsetDateTime since) {}

    private final JdbcClient jdbc;

    Blocks(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    boolean has(long user) {
        return jdbc.sql("SELECT COUNT(blocked_at) FROM app_user WHERE id = ?").param(user).query(Integer.class).single() > 0;
    }

    /** Newest first. */
    List<Blocked> all() {
        return jdbc.sql("""
            SELECT id AS account, blocked_at AS since FROM app_user WHERE blocked_at IS NOT NULL
            ORDER BY blocked_at DESC, id FETCH FIRST 200 ROWS ONLY""").query(Blocked.class).list();
    }
}
