package lk.warnings.web;

import lk.warnings.OracleTest;
import lk.warnings.Visitor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(OutputCaptureExtension.class)
class ErrorsTest extends OracleTest {
    @Autowired JdbcClient jdbc;
    @Autowired Errors errors;

    @Test void a_broken_database_rule_is_logged_without_the_email_address_oracle_quotes(CapturedOutput log) {
        String email = Visitor.newEmail(), sql = "INSERT INTO app_user (email, password_hash) VALUES (?, 'x')";
        jdbc.sql(sql).param(email).update();
        var broken = assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql(sql).param(email).update());
        assertTrue(broken.getMessage().contains(email), "Oracle no longer quotes the value, so brokenRule can go");
        assertEquals(409, errors.brokenRule(broken).getStatus());
        assertTrue(log.getAll().contains("ORA-1"), "The number is logged");
        assertFalse(log.getAll().contains(email));
    }
}
