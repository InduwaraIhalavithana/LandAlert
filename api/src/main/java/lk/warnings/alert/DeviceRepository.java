package lk.warnings.alert;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** The browsers that get alerts. Every question also asks whose it is. */
@Repository
class DeviceRepository {
    record Saved(String endpoint, String language, String pushKey) {}

    private final JdbcClient jdbc;

    DeviceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Saved> find(long user, String tokenHash) {
        return jdbc.sql("SELECT endpoint, language, push_key FROM device WHERE user_id = ? AND token_hash = ?").params(user, tokenHash).query(Saved.class).optional();
    }

    /** Until the caller's transaction ends, this person cannot save another device. False when the account is gone. */
    boolean lock(long user) {
        return jdbc.sql("SELECT id FROM app_user WHERE id = ? FOR UPDATE").param(user).query(Long.class).optional().isPresent();
    }

    /** What this browser still is for someone else goes: their alerts must not reach the person who uses it now. */
    void takeFromOthers(long user, String endpoint, String tokenHash) {
        jdbc.sql("DELETE FROM device WHERE (endpoint = ? OR token_hash = ?) AND user_id <> ?").params(endpoint, tokenHash, user).update();
    }

    /** The same browser stays the same row, also with a new address or after its cookies were deleted. */
    void save(long user, String endpoint, String browserKey, String secret, String pushKey, String tokenHash, String language) {
        // Only when it is in two rows: one with this address, one with this cookie.
        jdbc.sql("DELETE FROM device WHERE token_hash = ? AND endpoint <> ? AND EXISTS (SELECT 1 FROM device d WHERE d.endpoint = ?)")
            .params(tokenHash, endpoint, endpoint).update();
        int found = jdbc.sql("""
            UPDATE device SET endpoint = ?, browser_key = ?, secret = ?, push_key = ?, token_hash = ?, language = ?
            WHERE user_id = ? AND (endpoint = ? OR token_hash = ?)""")
            .params(endpoint, browserKey, secret, pushKey, tokenHash, language, user, endpoint, tokenHash).update();
        if (found == 0) jdbc.sql("INSERT INTO device (user_id, endpoint, browser_key, secret, push_key, token_hash, language) VALUES (?, ?, ?, ?, ?, ?, ?)")
            .params(user, endpoint, browserKey, secret, pushKey, tokenHash, language).update();
    }

    /** Keeps the newest ones. An old one is nearly always a browser whose data was cleared. */
    void keepNewest(long user, int most) {
        jdbc.sql("DELETE FROM device WHERE user_id = ? AND id NOT IN (SELECT id FROM device WHERE user_id = ? ORDER BY id DESC FETCH FIRST ? ROWS ONLY)")
            .params(user, user, most).update();
    }

    void delete(long user, String tokenHash) {
        jdbc.sql("DELETE FROM device WHERE user_id = ? AND token_hash = ?").params(user, tokenHash).update();
    }

    void deleteOfOthers(long user, String tokenHash) {
        jdbc.sql("DELETE FROM device WHERE user_id <> ? AND token_hash = ?").params(user, tokenHash).update();
    }

    void deleteAll(long user) {
        jdbc.sql("DELETE FROM device WHERE user_id = ?").param(user).update();
    }
}
