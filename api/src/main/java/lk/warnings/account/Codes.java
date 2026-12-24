package lk.warnings.account;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Optional;

/** Six-digit email codes: stored hashed, for one purpose, for 15 minutes, for 5 tries, and used once. */
@Repository
class Codes {
    enum Purpose { SIGN_UP, RESET }

    static final int MINUTES = 15;
    static final int TRIES = 5;

    private record Row(String codeHash, int tries) {}

    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final SecureRandom random = new SecureRandom();
    private final String noCode;

    Codes(JdbcClient jdbc, PasswordEncoder encoder) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.noCode = encoder.encode("no code");
    }

    /** Makes a code. It replaces an older one for the same address and purpose. */
    String issue(String email, Purpose purpose) {
        String code = "%06d".formatted(random.nextInt(1_000_000)), hash = encoder.encode(code);
        if (replace(email, purpose, hash)) return code;
        try {
            jdbc.sql("INSERT INTO email_code (code_hash, expires_at, email, purpose) VALUES (?, SYSTIMESTAMP + NUMTODSINTERVAL(?, 'MINUTE'), ?, ?)")
                .params(hash, MINUTES, email, purpose.name()).update();
        } catch (DuplicateKeyException e) {   // another request made one a moment ago
            replace(email, purpose, hash);
        }
        return code;
    }

    private boolean replace(String email, Purpose purpose, String hash) {
        return jdbc.sql("""
            UPDATE email_code SET code_hash = ?, tries = 0, expires_at = SYSTIMESTAMP + NUMTODSINTERVAL(?, 'MINUTE')
            WHERE email = ? AND purpose = ?""").params(hash, MINUTES, email, purpose.name()).update() == 1;
    }

    /**
     * True once for the right code. A wrong one is counted, so the caller must save the transaction and not throw inside it.
     * The row stays locked until then: two tries at the same moment both count, and one code cannot be used twice.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    boolean use(String email, Purpose purpose, String code) {
        Optional<Row> row = jdbc.sql("SELECT code_hash, tries FROM email_code WHERE email = ? AND purpose = ? AND expires_at > SYSTIMESTAMP FOR UPDATE")
            .params(email, purpose.name()).query(Row.class).optional().filter(r -> r.tries() < TRIES);
        // Always compare something: a quick answer would tell that no code was sent, so that the address has no account.
        boolean right = encoder.matches(code, row.map(Row::codeHash).orElse(noCode)) && row.isPresent();
        if (right) {
            jdbc.sql("DELETE FROM email_code WHERE email = ? AND purpose = ?").params(email, purpose.name()).update();
        } else if (row.isPresent()) {
            jdbc.sql("UPDATE email_code SET tries = tries + 1 WHERE email = ? AND purpose = ?").params(email, purpose.name()).update();
        }
        return right;
    }

    void deleteAll(String email) {
        jdbc.sql("DELETE FROM email_code WHERE email = ?").param(email).update();
    }

    /** Also removes the addresses of people who never finished signing up. */
    @Scheduled(cron = "0 5 * * * *")
    void removeOld() {
        jdbc.sql("DELETE FROM email_code WHERE expires_at < SYSTIMESTAMP").update();
    }
}
