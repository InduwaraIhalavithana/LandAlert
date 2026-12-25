package lk.warnings.limit;

import lk.warnings.web.Refused;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

/** Counts tries in the database, so a restart or a second copy of the API does not reset them. */
@Component
public class Limits {
    private record Count(long hits, long secondsLeft) {}

    private final JdbcClient jdbc;

    Limits(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Counts one try, and refuses it when there were already {@code max} in the window. Saved even if the caller fails later. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = Refused.class)
    public void take(String action, String who, int max, Duration window) {
        count(action, who, max, window);
    }

    /** The same inside the caller's transaction: when the caller fails, nothing was counted. For limits on what was done, not on tries. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void takeWithCaller(String action, String who, int max, Duration window) {
        count(action, who, max, window);
    }

    private void count(String action, String who, int max, Duration window) {
        String bucket = bucket(action, who);
        if (!add(bucket, window)) {
            try {
                jdbc.sql("INSERT INTO rate_limit (bucket, hits, ends_at) VALUES (?, 1, SYSTIMESTAMP + NUMTODSINTERVAL(?, 'SECOND'))")
                    .params(bucket, window.toSeconds()).update();
            } catch (DuplicateKeyException e) {   // another request made it a moment ago
                add(bucket, window);
            }
        }
        Count now = jdbc.sql("""
            SELECT hits, ROUND((CAST(SYS_EXTRACT_UTC(ends_at) AS DATE) - CAST(SYS_EXTRACT_UTC(SYSTIMESTAMP) AS DATE)) * 86400) AS seconds_left
            FROM rate_limit WHERE bucket = ?""").param(bucket).query(Count.class).single();
        if (now.hits() > max) throw Refused.tooMany(now.secondsLeft());
    }

    public void clear(String action, String who) {
        jdbc.sql("DELETE FROM rate_limit WHERE bucket = ?").param(bucket(action, who)).update();
    }

    @Scheduled(cron = "0 10 * * * *")
    void removeOld() {
        jdbc.sql("DELETE FROM rate_limit WHERE ends_at < SYSTIMESTAMP").update();
    }

    /** The update locks the row, so tries at the same moment are all counted. */
    private boolean add(String bucket, Duration window) {
        return jdbc.sql("""
            UPDATE rate_limit SET hits = CASE WHEN ends_at <= SYSTIMESTAMP THEN 1 ELSE hits + 1 END,
              ends_at = CASE WHEN ends_at <= SYSTIMESTAMP THEN SYSTIMESTAMP + NUMTODSINTERVAL(?, 'SECOND') ELSE ends_at END
            WHERE bucket = ?""").params(window.toSeconds(), bucket).update() == 1;
    }

    private static String bucket(String action, String who) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((action + ":" + who).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
