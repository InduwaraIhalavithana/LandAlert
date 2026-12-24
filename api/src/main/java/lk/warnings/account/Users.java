package lk.warnings.account;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
class Users {
    record User(long id, String email, String passwordHash, int passwordVersion) {}

    private static final String SELECT = "SELECT id, email, password_hash, password_version FROM app_user ";

    private final JdbcClient jdbc;

    Users(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<User> byEmail(String email) {
        return jdbc.sql(SELECT + "WHERE email = ?").param(email).query(User.class).optional();
    }

    Optional<User> byId(long id) {
        return jdbc.sql(SELECT + "WHERE id = ?").param(id).query(User.class).optional();
    }

    void add(String email, String passwordHash) {
        jdbc.sql("INSERT INTO app_user (email, password_hash) VALUES (?, ?)").params(email, passwordHash).update();
    }

    void setPassword(long id, String passwordHash) {
        jdbc.sql("UPDATE app_user SET password_hash = ?, password_version = password_version + 1 WHERE id = ?").params(passwordHash, id).update();
    }

    void delete(long id) {
        jdbc.sql("DELETE FROM app_user WHERE id = ?").param(id).update();
    }

    /** Signs this user out everywhere. Done here and not through Spring Session, so it is part of the caller's transaction. */
    void endSessions(long id) {
        jdbc.sql("DELETE FROM spring_session WHERE principal_name = ?").param(String.valueOf(id)).update();
    }
}
